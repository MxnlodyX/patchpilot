package io.github.mxnlodyx.patchpilot.scan.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchPreviewRequest.Selection;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.ProjectBlocker;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.Skipped;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.Upgrade;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchPreviewRequest;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchResponse.FileChange;
import io.github.mxnlodyx.patchpilot.scan.repository.ScanRepository;
import io.github.mxnlodyx.patchpilot.scan.service.GitHubScanSource.Snapshot;
import io.github.mxnlodyx.patchpilot.scan.service.NpmLockfileParser.Dependency;
import io.github.mxnlodyx.patchpilot.scan.service.NpmPatchRunner.DependencySection;
import io.github.mxnlodyx.patchpilot.scan.service.NpmPatchRunner.FilesAfterPatch;
import io.github.mxnlodyx.patchpilot.scan.service.NpmPatchRunner.RemoteDependencyBlocked;
import tools.jackson.core.JacksonException;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Service
public class PatchPreviewService {
    private static final String MANIFEST = "package.json";
    private static final String LOCKFILE = "package-lock.json";
    private static final Pattern PACKAGE_NAME = Pattern.compile("(?:@[a-zA-Z0-9][a-zA-Z0-9._-]*/)?[a-zA-Z0-9][a-zA-Z0-9._-]*");
    private static final Pattern STABLE_VERSION = Pattern.compile("[0-9]+(?:\\.[0-9]+){2}");

    private final ScanService scans;
    private final ScanRepository repositories;
    private final PatchSuggestionService suggestions;
    private final GitHubScanSource github;
    private final NpmPatchRunner npm;
    private final OsvClient osv;
    private final ObjectMapper mapper;

    PatchPreviewService(ScanService scans, ScanRepository repositories, PatchSuggestionService suggestions,
            GitHubScanSource github, NpmPatchRunner npm, OsvClient osv, ObjectMapper mapper) {
        this.scans = scans;
        this.repositories = repositories;
        this.suggestions = suggestions;
        this.github = github;
        this.npm = npm;
        this.osv = osv;
        this.mapper = mapper;
    }

    public PatchResponse preview(UUID scanId, UUID userId, PatchPreviewRequest request, String token) {
        String name = request.packageName();
        validatePackageName(name);

        try {
            var snapshot = resolveScannedSnapshot(scanId, userId, token);
            ProjectMatch match = selectProject(snapshot, request, token);
            Project project = match.project();
            int lockfileVersion = validateLockfile(project.lockfile());

            String targetVersion = suggestions.patchSuggestion(scanId, userId).stream()
                    .filter(item -> "npm".equals(item.ecosystem()) && name.equals(item.packageName())
                            && request.installedVersion().equals(item.installedVersion()))
                    .map(item -> item.suggestedVersion())
                    .filter(version -> version != null && STABLE_VERSION.matcher(version).matches())
                    .findFirst()
                    .orElseThrow(() -> unsupported("No verified upgrade for this dependency"));

            var patched = npm.regenerate(project.originalManifest(), project.originalLockfile(), lockfileVersion,
                    match.section(), name, targetVersion);
            ObjectNode expectedManifest = project.manifest().deepCopy();
            ((ObjectNode) expectedManifest.path(match.section().manifestKey())).put(name, targetVersion);
            var files = verifyPatch(project, lockfileVersion, expectedManifest, patched,
                    List.of(new Dependency(name, targetVersion)));

            return new PatchResponse(snapshot.owner() + "/" + snapshot.repository(), snapshot.branch(), snapshot.sha(),
                    name, request.installedVersion(), targetVersion, files);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not read GitHub or verify with OSV",
                    exception);
        }
    }

    public BatchPatchResponse previewSelected(UUID scanId, UUID userId, List<Selection> selections, String token) {
        var requested = new LinkedHashSet<Dependency>();
        for (Selection selection : selections) {
            validatePackageName(selection.packageName());
            requested.add(new Dependency(selection.packageName(), selection.installedVersion()));
        }

        try {
            var snapshot = resolveScannedSnapshot(scanId, userId, token);
            var targets = new LinkedHashMap<Dependency, String>();
            for (var suggestion : suggestions.patchSuggestionsFor(scanId, userId, requested)) {
                String version = suggestion.suggestedVersion();
                var dependency = new Dependency(suggestion.packageName(), suggestion.installedVersion());
                if (requested.contains(dependency) && version != null && STABLE_VERSION.matcher(version).matches()) {
                    targets.put(dependency, version);
                }
            }

            var upgrades = new ArrayList<Upgrade>();
            var skipped = new ArrayList<Skipped>();
            var blockers = new ArrayList<ProjectBlocker>();
            var files = new ArrayList<FileChange>();
            var matched = new LinkedHashSet<Dependency>();
            if (!targets.isEmpty()) {
                for (String path : github.findLockfiles(snapshot, token)) {
                    if (!isLockfilePath(path)) continue;
                    Optional<Project> project = discoverProject(snapshot, path, token, lockfile ->
                            NpmLockfileParser.parse(lockfile).stream().anyMatch(targets::containsKey));
                    if (project.isEmpty()) continue;

                    var npmProject = project.get();
                    var installed = Set.copyOf(NpmLockfileParser.parse(npmProject.lockfile()));
                    var candidates = new ArrayList<Candidate>();
                    for (var entry : targets.entrySet()) {
                        var dependency = entry.getKey();
                        if (!installed.contains(dependency)) continue;
                        matched.add(dependency);
                        var section = dependencySection(npmProject.manifest(), dependency.name());
                        boolean direct = section != null
                                && dependency.version().equals(lockedVersion(npmProject.lockfile(), dependency.name()));
                        if (!direct && !canUpdateTransitive(npmProject, dependency.name())) {
                            skipped.add(new Skipped(dependency.name(), dependency.version(), path,
                                    "This dependency needs an update to its parent package or project configuration"));
                            continue;
                        }
                        candidates.add(new Candidate(dependency, direct ? section : null, entry.getValue()));
                    }
                    if (candidates.isEmpty()) continue;

                    int firstSkip = skipped.size();
                    try {
                        int lockfileVersion = validateLockfile(npmProject.lockfile());
                        var result = resolveProject(npmProject, candidates, installed, lockfileVersion, skipped);
                        files.addAll(result.files());
                        upgrades.addAll(result.upgrades());
                    } catch (RemoteDependencyBlocked exception) {
                        candidates.forEach(candidate -> skipped.add(blocked(candidate, path, exception.getReason())));
                    } catch (ResponseStatusException exception) {
                        if (!HttpStatus.UNPROCESSABLE_ENTITY.equals(exception.getStatusCode())) throw exception;
                        for (Candidate candidate : candidates) {
                            skipped.add(skip(candidate, path, exception.getReason()));
                        }
                    }
                    var blocked = skipped.subList(firstSkip, skipped.size()).stream().filter(Skipped::projectBlocked).toList();
                    if (!blocked.isEmpty()) {
                        blockers.add(new ProjectBlocker(path, blocked.getFirst().reason(), blocked.size(),
                                NpmRemoteSources.inspect(npmProject.manifest(), npmProject.manifestPath(), npmProject.lockfile(), path)));
                    }
                }
            }
            for (Dependency dependency : requested) {
                if (!matched.contains(dependency)) {
                    String reason = targets.containsKey(dependency)
                            ? "Dependency not found in a supported standalone npm lockfile"
                            : "No verified upgrade for this dependency";
                    skipped.add(new Skipped(dependency.name(), dependency.version(), null, reason));
                }
            }
            return new BatchPatchResponse(snapshot.owner() + "/" + snapshot.repository(), snapshot.branch(), snapshot.sha(),
                    upgrades, skipped, files, blockers);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not read GitHub or verify with OSV", exception);
        }
    }

    private ProjectPatch resolveProject(Project project, List<Candidate> candidates, Set<Dependency> installed,
            int lockfileVersion, List<Skipped> skipped) {
        var pending = new ArrayDeque<List<Candidate>>();
        pending.add(candidates.stream().sorted(Comparator.comparing(candidate -> candidate.section() == null)).toList());
        var accepted = new ArrayList<Candidate>();
        var result = new ProjectPatch(List.of(), List.of());
        var requiredUrls = NpmRemoteSources.unresolvedAtRoot(project.manifest(), project.lockfile(), project.manifestPath());
        boolean sharedUrl = requiredUrls.stream().anyMatch(source -> candidates.stream().noneMatch(candidate ->
                candidate.section() != null && source.packageName().equals(candidate.installed().name())));
        try (var workspace = npm.openWorkspace()) {
            while (!pending.isEmpty()) {
                var group = pending.removeFirst();
                var combined = new ArrayList<>(accepted);
                combined.addAll(group);
                try {
                    var attempt = prepareProject(workspace, project, combined, installed, lockfileVersion);
                    if (attempt.rejected().isEmpty()) {
                        accepted = combined;
                        result = attempt.patch();
                    } else if (accepted.stream().anyMatch(attempt.rejected()::containsKey)) {
                        splitOrSkip(pending, group, skipped, project.lockfilePath(),
                                "This update conflicts with another verified dependency upgrade");
                    } else {
                        var remaining = group.stream().filter(candidate -> !attempt.rejected().containsKey(candidate)).toList();
                        attempt.rejected().forEach((candidate, reason) -> skipped.add(skip(candidate, project.lockfilePath(), reason)));
                        // Regenerate without rejected selections so their changes cannot enter the PR.
                        if (!remaining.isEmpty()) pending.addFirst(remaining);
                    }
                } catch (RemoteDependencyBlocked exception) {
                    if (sharedUrl || group.size() == 1) {
                        group.forEach(candidate -> skipped.add(blocked(candidate, project.lockfilePath(), exception.getReason())));
                        if (sharedUrl) {
                            pending.forEach(batch -> batch.forEach(candidate ->
                                    skipped.add(blocked(candidate, project.lockfilePath(), exception.getReason()))));
                            break;
                        }
                    } else {
                        splitOrSkip(pending, group, skipped, project.lockfilePath(), exception.getReason());
                    }
                } catch (ResponseStatusException exception) {
                    if (HttpStatus.UNPROCESSABLE_ENTITY.equals(exception.getStatusCode())) {
                        splitOrSkip(pending, group, skipped, project.lockfilePath(), exception.getReason());
                    } else if (HttpStatus.GATEWAY_TIMEOUT.equals(exception.getStatusCode())) {
                        pending.addFirst(group);
                        pending.forEach(batch -> batch.forEach(candidate -> skipped.add(
                                skip(candidate, project.lockfilePath(), "npm ran out of time while checking this upgrade"))));
                        break;
                    } else {
                        throw exception;
                    }
                }
            }
        }
        return result;
    }

    private Skipped blocked(Candidate candidate, String path, String reason) {
        return new Skipped(candidate.installed().name(), candidate.installed().version(), path, reason, true);
    }

    private void splitOrSkip(ArrayDeque<List<Candidate>> pending, List<Candidate> group, List<Skipped> skipped,
            String path, String reason) {
        if (group.size() == 1) {
            skipped.add(skip(group.getFirst(), path, reason));
            return;
        }
        int midpoint = group.size() / 2;
        pending.addFirst(group.subList(midpoint, group.size()));
        pending.addFirst(group.subList(0, midpoint));
    }

    private ProjectAttempt prepareProject(NpmPatchRunner.Workspace workspace, Project project,
            List<Candidate> candidates, Set<Dependency> installed, int lockfileVersion) {
        var expectedManifest = project.manifest().deepCopy();
        var transitive = new LinkedHashSet<String>();
        for (Candidate candidate : candidates) {
            String name = candidate.installed().name();
            if (candidate.section() == null) {
                transitive.add(name);
            } else {
                ((ObjectNode) expectedManifest.path(candidate.section().manifestKey())).put(name, candidate.targetVersion());
            }
        }
        String manifest = expectedManifest.equals(project.manifest()) ? project.originalManifest()
                : formatManifest(expectedManifest, project.originalManifest());
        var patched = workspace.regenerate(manifest, project.originalLockfile(), lockfileVersion, List.copyOf(transitive));

        var lockfile = verifiedLockfile(project, lockfileVersion, expectedManifest, patched);
        var resolved = Set.copyOf(NpmLockfileParser.parse(lockfile));
        var targets = new LinkedHashSet<Dependency>();
        var upgrades = new LinkedHashMap<Candidate, Upgrade>();
        var rejected = new LinkedHashMap<Candidate, String>();
        for (Candidate candidate : candidates) {
            Dependency old = candidate.installed();
            if (resolved.contains(old)) {
                rejected.put(candidate, old.name() + " still resolves to " + old.version() + ". Its parent dependency may need an upgrade.");
                continue;
            }
            String version = candidate.targetVersion();
            if (candidate.section() == null) {
                var replacements = resolved.stream().filter(item -> item.name().equals(old.name())).toList();
                var newVersions = replacements.stream().filter(item -> !installed.contains(item)).toList();
                var possible = newVersions.isEmpty() ? replacements : newVersions;
                if (possible.size() != 1) {
                    rejected.put(candidate, "Could not verify a single replacement version for " + old.name());
                    continue;
                }
                version = possible.getFirst().version();
                if (!STABLE_VERSION.matcher(version).matches()) {
                    rejected.put(candidate, "npm did not resolve a stable version for " + old.name());
                    continue;
                }
                targets.addAll(replacements);
            } else {
                if (!version.equals(lockedVersion(lockfile, old.name()))) {
                    rejected.put(candidate, "npm did not resolve the requested target version for " + old.name());
                    continue;
                }
                targets.add(new Dependency(old.name(), version));
            }
            upgrades.put(candidate, new Upgrade(old.name(), old.version(), version, project.lockfilePath()));
        }
        if (!targets.isEmpty()) {
            var findings = osv.findNpmAdvisories(List.copyOf(targets));
            for (var candidate : upgrades.keySet()) {
                boolean vulnerable = findings.stream().anyMatch(finding -> finding.packageName().equals(candidate.installed().name()));
                if (vulnerable) rejected.put(candidate, "The generated lockfile resolves to a version with an OSV advisory");
            }
        }
        return new ProjectAttempt(new ProjectPatch(List.copyOf(upgrades.values()), fileChanges(project, patched).stream()
                .filter(file -> !file.before().equals(file.after())).toList()), rejected);
    }

    private boolean canUpdateTransitive(Project project, String name) {
        return !project.manifest().has("workspaces") && List.of("dependencies", "devDependencies",
                "optionalDependencies", "peerDependencies").stream().noneMatch(section -> project.manifest().path(section).has(name));
    }

    private Skipped skip(Candidate candidate, String path, String reason) {
        return new Skipped(candidate.installed().name(), candidate.installed().version(), path,
                candidate.section() == null ? reason : "Target " + candidate.targetVersion() + " · " + reason);
    }

    private Snapshot resolveScannedSnapshot(UUID scanId, UUID userId, String token) {
        var scan = scans.summary(scanId, userId);
        if (!"COMPLETED".equals(scan.status()) || scan.branch() == null || scan.commitSha() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Run a completed scan with a branch and commit first");
        }
        long githubRepoId = repositories.findGithubRepositoryId(scanId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Scan not found"));
        var snapshot = github.resolveSnapshot(githubRepoId, scan.branch(), token);
        if (!snapshot.sha().equals(scan.commitSha())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The branch has changed. Run a new scan first.");
        }
        return snapshot;
    }

    private void validatePackageName(String name) {
        if (!PACKAGE_NAME.matcher(name).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected an npm package name");
        }
    }

    private String formatManifest(ObjectNode manifest, String original) {
        if (original.strip().indexOf('\n') < 0) {
            return mapper.writeValueAsString(manifest) + (original.endsWith("\n") ? "\n" : "");
        }
        String eol = original.contains("\r\n") ? "\r\n" : "\n";
        var indentation = Pattern.compile("(?m)^([ \\t]+)\"").matcher(original);
        var indenter = new DefaultIndenter(indentation.find() ? indentation.group(1) : "  ", eol);
        var printer = new DefaultPrettyPrinter(Separators.createDefaultInstance()
                .withObjectNameValueSpacing(Separators.Spacing.AFTER))
                .withObjectIndenter(indenter).withArrayIndenter(indenter);
        return mapper.writer().with(printer).writeValueAsString(manifest) + (original.endsWith("\n") ? eol : "");
    }

    private List<FileChange> verifyPatch(Project project, int lockfileVersion, ObjectNode expectedManifest,
            FilesAfterPatch patched, List<Dependency> targets) {
        ObjectNode updatedLockfile = verifiedLockfile(project, lockfileVersion, expectedManifest, patched);
        if (targets.stream().anyMatch(dependency ->
                !dependency.version().equals(lockedVersion(updatedLockfile, dependency.name())))) {
            throw unsupported("npm did not resolve the requested target versions");
        }
        verifyAdvisories(targets);
        return fileChanges(project, patched);
    }

    private ObjectNode verifiedLockfile(Project project, int lockfileVersion, ObjectNode expectedManifest,
            FilesAfterPatch patched) {
        if (!expectedManifest.equals(parseObject(patched.manifest(), project.manifestPath()))) {
            throw unsupported("npm changed fields outside the selected dependencies");
        }
        ObjectNode updatedLockfile = parseObject(patched.lockfile(), project.lockfilePath());
        if (validateLockfile(updatedLockfile) != lockfileVersion) {
            throw unsupported("npm changed the lockfile version");
        }
        return updatedLockfile;
    }

    private void verifyAdvisories(List<Dependency> targets) {
        if (!osv.findNpmAdvisories(targets).isEmpty()) {
            throw unsupported("The generated lockfile resolves to a version with an OSV advisory");
        }
    }

    private List<FileChange> fileChanges(Project project, FilesAfterPatch patched) {
        return List.of(new FileChange(project.manifestPath(), project.originalManifest(), patched.manifest()),
                new FileChange(project.lockfilePath(), project.originalLockfile(), patched.lockfile()));
    }

    private ProjectMatch selectProject(Snapshot snapshot, PatchPreviewRequest request, String token) {
        String selectedPath = request.lockfilePath();
        if (selectedPath != null) {
            if (!isLockfilePath(selectedPath)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a relative package-lock.json path");
            }
            return findProject(snapshot, selectedPath, request, token)
                    .orElseThrow(() -> unsupported("The selected lockfile has no matching direct dependency in a standalone npm project"));
        }

        var matchingPaths = new ArrayList<String>();
        ProjectMatch firstMatch = null;
        for (String path : github.findLockfiles(snapshot, token)) {
            try {
                ProjectMatch project = findProject(snapshot, path, request, token).orElse(null);
                if (project != null) {
                    matchingPaths.add(path);
                    if (firstMatch == null) {
                        firstMatch = project;
                    }
                }
            } catch (ResponseStatusException exception) {
                if (!exception.getStatusCode().equals(HttpStatus.UNPROCESSABLE_ENTITY)) {
                    throw exception;
                }
                // A committed fixture or incomplete project can have an unreadable lockfile or manifest.
            }
        }
        if (firstMatch == null) {
            throw unsupported("No standalone npm project declares this package and version in dependencies or devDependencies.");
        }
        if (matchingPaths.size() > 1) {
            var exception = new ResponseStatusException(HttpStatus.CONFLICT,
                    "This dependency is in multiple npm projects. Choose which lockfile to preview.");
            exception.getBody().setProperty("lockfilePaths", List.copyOf(matchingPaths));
            throw exception;
        }
        return firstMatch;
    }

    private Optional<ProjectMatch> findProject(Snapshot snapshot, String lockfilePath, PatchPreviewRequest request, String token) {
        return readProject(snapshot, lockfilePath, token,
                lockfile -> request.installedVersion().equals(lockedVersion(lockfile, request.packageName())))
                .flatMap(project -> Optional.ofNullable(dependencySection(project.manifest(), request.packageName()))
                        .map(section -> new ProjectMatch(project, section)));
    }

    private Optional<Project> discoverProject(Snapshot snapshot, String path, String token, Predicate<ObjectNode> match) {
        try {
            return readProject(snapshot, path, token, match);
        } catch (ResponseStatusException exception) {
            if (!HttpStatus.UNPROCESSABLE_ENTITY.equals(exception.getStatusCode())) throw exception;
            return Optional.empty();
        }
    }

    private Optional<Project> readProject(Snapshot snapshot, String lockfilePath, String token,
            Predicate<ObjectNode> match) {
        String originalLockfile = github.readFile(snapshot, lockfilePath, token);
        ObjectNode lockfile = parseObject(originalLockfile, lockfilePath);
        if (!match.test(lockfile)) {
            return Optional.empty();
        }

        String manifestPath = lockfilePath.substring(0, lockfilePath.length() - LOCKFILE.length()) + MANIFEST;
        return github.findFile(snapshot, manifestPath, token).map(originalManifest -> {
            ObjectNode manifest = parseObject(originalManifest, manifestPath);
            return new Project(manifestPath, lockfilePath, originalManifest, originalLockfile, manifest, lockfile);
        });
    }

    private DependencySection dependencySection(ObjectNode manifest, String name) {
        boolean production = manifest.path(DependencySection.PRODUCTION.manifestKey()).path(name).isTextual();
        boolean development = manifest.path(DependencySection.DEVELOPMENT.manifestKey()).path(name).isTextual();
        if (manifest.has("workspaces") || manifest.path("optionalDependencies").has(name) || production == development) {
            return null;
        }
        return production ? DependencySection.PRODUCTION : DependencySection.DEVELOPMENT;
    }

    private boolean isLockfilePath(String path) {
        return (path.equals(LOCKFILE) || path.endsWith("/" + LOCKFILE))
                && path.indexOf('\\') < 0 && path.chars().noneMatch(Character::isISOControl)
                && List.of(path.split("/", -1)).stream().noneMatch(segment -> segment.isBlank()
                        || segment.equals(".") || segment.equals("..") || segment.equals("node_modules"));
    }

    private ObjectNode parseObject(String content, String name) {
        try {
            if (mapper.readTree(content) instanceof ObjectNode object) {
                return object;
            }
        } catch (JacksonException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, name + " is not valid JSON", exception);
        }
        throw unsupported(name + " must contain a JSON object");
    }

    private int validateLockfile(ObjectNode lockfile) {
        int version = lockfile.path("lockfileVersion").asInt();
        JsonNode packages = lockfile.path("packages");
        if ((version != 2 && version != 3) || !packages.isObject()) {
            throw unsupported("Expected an npm package-lock.json with lockfileVersion 2 or 3");
        }
        packages.forEach(this::validateRegistryPackage);

        // Lockfile v2 can also carry a legacy, nested dependencies tree.
        var pending = new ArrayDeque<JsonNode>();
        lockfile.path("dependencies").forEach(pending::add);
        while (!pending.isEmpty()) {
            JsonNode entry = pending.remove();
            validateRegistryPackage(entry);
            entry.path("dependencies").forEach(pending::add);
        }
        return version;
    }

    private void validateRegistryPackage(JsonNode entry) {
        JsonNode resolved = entry.path("resolved");
        if (!resolved.isMissingNode() && !NpmRemoteSources.isPublicRegistryUrl(resolved.asText())) {
            if (NpmRemoteSources.httpUrl(resolved.asText()) != null) {
                throw new RemoteDependencyBlocked("The lockfile contains a tarball URL outside the supported public npm registry");
            }
            throw unsupported("Patch previews support lockfiles from the public npm registry");
        }
        if (entry.path("link").asBoolean()) {
            throw unsupported("Patch previews support lockfiles from the public npm registry");
        }
    }

    private String lockedVersion(ObjectNode lockfile, String name) {
        return lockfile.path("packages").path("node_modules/" + name).path("version").asText("");
    }

    private ResponseStatusException unsupported(String reason) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, reason);
    }

    private record Project(String manifestPath, String lockfilePath, String originalManifest, String originalLockfile,
                           ObjectNode manifest, ObjectNode lockfile) {}
    private record ProjectMatch(Project project, DependencySection section) {}
    private record Candidate(Dependency installed, DependencySection section, String targetVersion) {}
    private record ProjectPatch(List<Upgrade> upgrades, List<FileChange> files) {}
    private record ProjectAttempt(ProjectPatch patch, Map<Candidate, String> rejected) {}
}
