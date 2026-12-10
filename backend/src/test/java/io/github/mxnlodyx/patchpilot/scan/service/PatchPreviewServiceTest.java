package io.github.mxnlodyx.patchpilot.scan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchPreviewRequest.Selection;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.ProjectBlocker;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.RemoteSource;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.Skipped;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.Upgrade;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchPreviewRequest;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchResponse.FileChange;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchSuggestionResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanSummary;
import io.github.mxnlodyx.patchpilot.scan.repository.ScanRepository;
import io.github.mxnlodyx.patchpilot.scan.service.GitHubScanSource.Snapshot;
import io.github.mxnlodyx.patchpilot.scan.service.NpmLockfileParser.Dependency;
import io.github.mxnlodyx.patchpilot.scan.service.NpmPatchRunner.DependencySection;
import io.github.mxnlodyx.patchpilot.scan.service.NpmPatchRunner.FilesAfterPatch;
import io.github.mxnlodyx.patchpilot.scan.service.NpmPatchRunner.RemoteDependencyBlocked;
import tools.jackson.databind.json.JsonMapper;

class PatchPreviewServiceTest {
    private static final String SHA = "a".repeat(40);
    private static final Snapshot SNAPSHOT = new Snapshot("example", "repo", "main", SHA, null);
    private static final PatchPreviewRequest REQUEST = new PatchPreviewRequest("example-package", "1.9.0", null);
    private static final String MANIFEST = """
            {"name":"root","dependencies":{"example-package":"^1.9.0"}}
            """;
    private static final String LOCKFILE = """
            {"lockfileVersion":3,"packages":{"":{},"node_modules/example-package":{
            "version":"1.9.0","resolved":"https://registry.npmjs.org/example-package/-/example-package-1.9.0.tgz"}}}
            """;

    private final UUID scanId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final ScanService scans = mock(ScanService.class);
    private final ScanRepository repositories = mock(ScanRepository.class);
    private final PatchSuggestionService suggestions = mock(PatchSuggestionService.class);
    private final GitHubScanSource github = mock(GitHubScanSource.class);
    private final NpmPatchRunner npm = mock(NpmPatchRunner.class);
    private final NpmPatchRunner.Workspace workspace = mock(NpmPatchRunner.Workspace.class);
    private final OsvClient osv = mock(OsvClient.class);
    private final PatchPreviewService previews = new PatchPreviewService(
            scans, repositories, suggestions, github, npm, osv, new JsonMapper());

    @BeforeEach
    void setUp() {
        when(scans.summary(scanId, userId)).thenReturn(
                new ScanSummary(scanId, "example/repo", "main", SHA, "COMPLETED", Instant.EPOCH, 1));
        when(repositories.findGithubRepositoryId(scanId, userId)).thenReturn(Optional.of(42L));
    }

    @Test
    void previewsVerifiedChangesAtTheScannedCommit() {
        givenFiles(LOCKFILE);
        when(suggestions.patchSuggestion(scanId, userId)).thenReturn(List.of(
                new PatchSuggestionResponse("npm", "example-package", "1.9.0", List.of("TEST-1"), "1.11.0")));
        String updatedManifest = MANIFEST.replace("^1.9.0", "1.11.0");
        String updatedLockfile = LOCKFILE.replace("1.9.0", "1.11.0");
        when(npm.regenerate(MANIFEST, LOCKFILE, 3, DependencySection.PRODUCTION, "example-package", "1.11.0"))
                .thenReturn(new FilesAfterPatch(updatedManifest, updatedLockfile));
        when(osv.findNpmAdvisories(List.of(new Dependency("example-package", "1.11.0")))).thenReturn(List.of());

        var result = previews.preview(scanId, userId, REQUEST, "test-token");

        assertThat(result.baseCommitSha()).isEqualTo(SHA);
        assertThat(result.targetVersion()).isEqualTo("1.11.0");
        assertThat(result.files()).containsExactly(
                new FileChange("package.json", MANIFEST, updatedManifest),
                new FileChange("package-lock.json", LOCKFILE, updatedLockfile));
        verify(osv).findNpmAdvisories(List.of(new Dependency("example-package", "1.11.0")));
    }

    @Test
    void combinesSelectedProductionAndDevelopmentDependenciesIntoOneProjectDiff() {
        when(npm.openWorkspace()).thenReturn(workspace);
        String path = "frontend/package-lock.json";
        when(github.resolveSnapshot(42L, "main", "test-token")).thenReturn(SNAPSHOT);
        when(github.findLockfiles(SNAPSHOT, "test-token")).thenReturn(List.of(path));
        String manifest = """
                {
                  "name": "frontend",
                  "dependencies": { "example-package": "1.9.0" },
                  "devDependencies": { "example-tool": "3.0.0" }
                }
                """;
        String lockfile = """
                {"lockfileVersion":3,"packages":{
                  "":{},
                  "node_modules/example-package":{"version":"1.9.0"},
                  "node_modules/example-tool":{"version":"3.0.0"},
                  "node_modules/transitive-only":{"version":"4.0.0"}
                }}
                """;
        givenFiles("frontend/", manifest, lockfile);
        var selections = List.of(new Selection("example-package", "1.9.0"),
                new Selection("example-tool", "3.0.0"), new Selection("transitive-only", "4.0.0"));
        when(suggestions.patchSuggestionsFor(scanId, userId, Set.of(new Dependency("example-package", "1.9.0"),
                new Dependency("example-tool", "3.0.0"), new Dependency("transitive-only", "4.0.0"))))
                .thenReturn(List.of(
                        new PatchSuggestionResponse("npm", "example-package", "1.9.0", List.of("TEST-1"), "1.11.0"),
                        new PatchSuggestionResponse("npm", "example-tool", "3.0.0", List.of("TEST-2"), "3.1.0"),
                        new PatchSuggestionResponse("npm", "transitive-only", "4.0.0", List.of("TEST-3"), "4.1.0")));
        var mapper = new JsonMapper();
        String updatedLockfile = lockfile.replace("1.9.0", "1.11.0").replace("3.0.0", "3.1.0");
        when(workspace.regenerate(anyString(), eq(lockfile), eq(3), eq(List.of()))).thenAnswer(invocation -> {
            String updatedManifest = invocation.getArgument(0);
            var parsed = mapper.readTree(updatedManifest);
            assertThat(parsed.path("dependencies").path("example-package").asText()).isEqualTo("1.11.0");
            String generated = "3.1.0".equals(parsed.path("devDependencies").path("example-tool").asText())
                    ? updatedLockfile : updatedLockfile.replace("3.1.0", "3.0.0");
            return new FilesAfterPatch(updatedManifest, generated);
        });
        when(workspace.regenerate(anyString(), eq(lockfile), eq(3), eq(List.of("transitive-only"))))
                .thenAnswer(invocation -> new FilesAfterPatch(invocation.getArgument(0), updatedLockfile));
        var verified = List.of(new Dependency("example-package", "1.11.0"), new Dependency("example-tool", "3.1.0"));
        when(osv.findNpmAdvisories(verified)).thenReturn(List.of());

        var result = previews.previewSelected(scanId, userId, selections, "test-token");

        verify(workspace).regenerate(anyString(), eq(lockfile), eq(3), eq(List.of()));
        verify(workspace).regenerate(anyString(), eq(lockfile), eq(3), eq(List.of("transitive-only")));
        verify(osv, times(2)).findNpmAdvisories(verified);
        assertThat(result.upgrades()).containsExactly(new Upgrade("example-package", "1.9.0", "1.11.0", path),
                new Upgrade("example-tool", "3.0.0", "3.1.0", path));
        assertThat(result.skipped()).containsExactly(new Skipped("transitive-only", "4.0.0", path,
                "transitive-only still resolves to 4.0.0. Its parent dependency may need an upgrade."));
        assertThat(result.files()).extracting(FileChange::path).containsExactly("frontend/package.json", path);
    }

    @Test
    void previewsOnlyTheLockfileForACompatibleTransitiveUpdate() {
        when(npm.openWorkspace()).thenReturn(workspace);
        String lockfile = LOCKFILE.replace("node_modules/example-package", "node_modules/parent/node_modules/example-package");
        givenFiles(lockfile);
        String manifest = "{\"dependencies\":{\"parent\":\"1.0.0\"}}";
        when(github.findFile(SNAPSHOT, "package.json", "test-token")).thenReturn(Optional.of(manifest));
        when(suggestions.patchSuggestionsFor(scanId, userId, Set.of(new Dependency("example-package", "1.9.0"))))
                .thenReturn(List.of(new PatchSuggestionResponse("npm", "example-package", "1.9.0", List.of("TEST-1"), "1.11.0")));
        String updated = lockfile.replace("1.9.0", "1.12.0");
        when(workspace.regenerate(manifest, lockfile, 3, List.of("example-package")))
                .thenReturn(new FilesAfterPatch(manifest, updated));

        var result = previews.previewSelected(scanId, userId, List.of(new Selection("example-package", "1.9.0")), "test-token");

        assertThat(result.upgrades()).containsExactly(new Upgrade("example-package", "1.9.0", "1.12.0", "package-lock.json"));
        assertThat(result.files()).containsExactly(new FileChange("package-lock.json", lockfile, updated));
        assertThat(result.previewFingerprint()).matches("[a-f0-9]{64}");
        verify(osv).findNpmAdvisories(List.of(new Dependency("example-package", "1.12.0")));
    }

    @Test
    void separatesFailedNpmResolutionFromCompatibleSelectedUpgrades() {
        when(npm.openWorkspace()).thenReturn(workspace);
        String lockfile = """
                {"lockfileVersion":3,"packages":{"":{},
                    "node_modules/example-package":{"version":"1.9.0"},
                    "node_modules/blocked":{"version":"4.0.0"}}}
                """;
        givenFiles(lockfile);
        var direct = new Dependency("example-package", "1.9.0");
        var transitive = new Dependency("blocked", "4.0.0");
        when(suggestions.patchSuggestionsFor(scanId, userId, Set.of(direct, transitive))).thenReturn(List.of(
                new PatchSuggestionResponse("npm", "blocked", "4.0.0", List.of("TEST-2"), "4.1.0"),
                new PatchSuggestionResponse("npm", "example-package", "1.9.0", List.of("TEST-1"), "1.11.0")));
        when(workspace.regenerate(anyString(), eq(lockfile), eq(3), eq(List.of("blocked"))))
                .thenThrow(new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "npm E404: package unavailable"));
        when(workspace.regenerate(anyString(), eq(lockfile), eq(3), eq(List.of())))
                .thenAnswer(invocation -> new FilesAfterPatch(invocation.getArgument(0), lockfile.replace("1.9.0", "1.11.0")));

        var result = previews.previewSelected(scanId, userId, List.of(
                new Selection("blocked", "4.0.0"), new Selection("example-package", "1.9.0")), "test-token");

        assertThat(result.upgrades()).containsExactly(new Upgrade("example-package", "1.9.0", "1.11.0", "package-lock.json"));
        assertThat(result.skipped()).containsExactly(new Skipped("blocked", "4.0.0", "package-lock.json",
                "npm E404: package unavailable"));
        assertThat(result.files().getLast().after()).contains("\"version\":\"4.0.0\"");
    }

    @Test
    void reportsAnUnchangedRootTarballOnceAndContinuesWithOtherProjects() {
        String manifest = """
                {"dependencies":{"example-package":"^1.9.0","other-package":"1.0.0","root-blocker":"https://packages.example/auth-secret/archive.tgz"}}
                """;
        String rootLockfile = LOCKFILE.replace("\"packages\":{", "\"packages\":{\"node_modules/other-package\":{\"version\":\"1.0.0\"},");
        when(github.resolveSnapshot(42L, "main", "test-token")).thenReturn(SNAPSHOT);
        when(github.findLockfiles(SNAPSHOT, "test-token")).thenReturn(List.of("package-lock.json", "app/package-lock.json"));
        givenFiles("", manifest, rootLockfile);
        givenFiles("app/", MANIFEST, LOCKFILE);
        when(npm.openWorkspace()).thenReturn(workspace);
        when(suggestions.patchSuggestionsFor(scanId, userId, Set.of(new Dependency("example-package", "1.9.0"),
                new Dependency("other-package", "1.0.0"))))
                .thenReturn(List.of(new PatchSuggestionResponse("npm", "example-package", "1.9.0", List.of("TEST-1"), "1.11.0"),
                        new PatchSuggestionResponse("npm", "other-package", "1.0.0", List.of("TEST-2"), "1.0.1")));
        when(workspace.regenerate(anyString(), eq(rootLockfile), eq(3), eq(List.of()))).thenThrow(new RemoteDependencyBlocked());
        when(workspace.regenerate(anyString(), eq(LOCKFILE), eq(3), eq(List.of())))
                .thenAnswer(invocation -> new FilesAfterPatch(invocation.getArgument(0), LOCKFILE.replace("1.9.0", "1.11.0")));

        var result = previews.previewSelected(scanId, userId, List.of(new Selection("example-package", "1.9.0"),
                new Selection("other-package", "1.0.0")), "test-token");

        assertThat(result.blockers()).containsExactly(new ProjectBlocker("package-lock.json",
                new RemoteDependencyBlocked().getReason(), 2,
                List.of(new RemoteSource("root-blocker", "packages.example", "package.json", "dependencies"))));
        assertThat(result.skipped()).extracting(Skipped::projectBlocked).containsExactly(true, true);
        assertThat(result.upgrades()).containsExactly(new Upgrade("example-package", "1.9.0", "1.11.0", "app/package-lock.json"));
        assertThat(result.files()).extracting(FileChange::path).containsExactly("app/package.json", "app/package-lock.json");
        assertThat(result.blockers().toString()).doesNotContain("auth-secret");
        verify(workspace).regenerate(anyString(), eq(rootLockfile), eq(3), eq(List.of()));
        verify(workspace).regenerate(anyString(), eq(LOCKFILE), eq(3), eq(List.of()));
    }

    @Test
    void previewsADevelopmentDependencyInANestedProject() {
        when(github.resolveSnapshot(42L, "main", "test-token")).thenReturn(SNAPSHOT);
        when(github.findLockfiles(SNAPSHOT, "test-token")).thenReturn(List.of("frontend/package-lock.json"));
        String manifest = MANIFEST.replace("dependencies", "devDependencies");
        givenFiles("frontend/", manifest, LOCKFILE);
        when(suggestions.patchSuggestion(scanId, userId)).thenReturn(List.of(
                new PatchSuggestionResponse("npm", "example-package", "1.9.0", List.of("TEST-1"), "1.11.0")));
        String updatedManifest = manifest.replace("^1.9.0", "1.11.0");
        String updatedLockfile = LOCKFILE.replace("1.9.0", "1.11.0");
        when(npm.regenerate(manifest, LOCKFILE, 3, DependencySection.DEVELOPMENT, "example-package", "1.11.0"))
                .thenReturn(new FilesAfterPatch(updatedManifest, updatedLockfile));
        when(osv.findNpmAdvisories(List.of(new Dependency("example-package", "1.11.0")))).thenReturn(List.of());

        assertThat(previews.preview(scanId, userId, REQUEST, "test-token").files()).containsExactly(
                new FileChange("frontend/package.json", manifest, updatedManifest),
                new FileChange("frontend/package-lock.json", LOCKFILE, updatedLockfile));
    }

    @Test
    void asksForALockfileWhenMultipleProjectsMatchAndPreviewsOnlyTheSelectedOne() {
        when(github.resolveSnapshot(42L, "main", "test-token")).thenReturn(SNAPSHOT);
        List<String> paths = List.of("app/package-lock.json", "tools/package-lock.json");
        when(github.findLockfiles(SNAPSHOT, "test-token")).thenReturn(paths);
        givenFiles("app/", MANIFEST, LOCKFILE);
        givenFiles("tools/", MANIFEST, LOCKFILE);
        assertThatThrownBy(() -> previews.preview(scanId, userId, REQUEST, "test-token"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(error.getBody().getProperties()).containsEntry("lockfilePaths", paths);
                });
        verifyNoInteractions(suggestions, npm, osv);

        when(suggestions.patchSuggestion(scanId, userId)).thenReturn(List.of(
                new PatchSuggestionResponse("npm", "example-package", "1.9.0", List.of("TEST-1"), "1.11.0")));
        String updatedManifest = MANIFEST.replace("^1.9.0", "1.11.0");
        String updatedLockfile = LOCKFILE.replace("1.9.0", "1.11.0");
        when(npm.regenerate(MANIFEST, LOCKFILE, 3, DependencySection.PRODUCTION, "example-package", "1.11.0"))
                .thenReturn(new FilesAfterPatch(updatedManifest, updatedLockfile));
        when(osv.findNpmAdvisories(List.of(new Dependency("example-package", "1.11.0")))).thenReturn(List.of());

        var selected = new PatchPreviewRequest("example-package", "1.9.0", paths.get(1));
        assertThat(previews.preview(scanId, userId, selected, "test-token").files()).containsExactly(
                new FileChange("tools/package.json", MANIFEST, updatedManifest),
                new FileChange("tools/package-lock.json", LOCKFILE, updatedLockfile));
    }

    @Test
    void rejectsABranchThatMovedSinceTheScan() {
        when(github.resolveSnapshot(42L, "main", "test-token"))
                .thenReturn(new Snapshot("example", "repo", "main", "b".repeat(40), null));

        assertThatThrownBy(() -> previews.preview(scanId, userId, REQUEST, "test-token"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verifyNoInteractions(suggestions, npm, osv);
    }

    @Test
    void rejectsAnExternalTarballBeforeRunningNpm() {
        givenFiles(LOCKFILE.replace("registry.npmjs.org", "downloads.example"));

        assertThatThrownBy(() -> previews.preview(scanId, userId, REQUEST, "test-token"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
        verifyNoInteractions(suggestions, npm, osv);
    }

    private void givenFiles(String lockfile) {
        when(github.resolveSnapshot(42L, "main", "test-token")).thenReturn(SNAPSHOT);
        when(github.findLockfiles(SNAPSHOT, "test-token")).thenReturn(List.of("package-lock.json"));
        givenFiles("", MANIFEST, lockfile);
    }

    private void givenFiles(String prefix, String manifest, String lockfile) {
        when(github.findFile(SNAPSHOT, prefix + "package.json", "test-token")).thenReturn(Optional.of(manifest));
        when(github.readFile(SNAPSHOT, prefix + "package-lock.json", "test-token")).thenReturn(lockfile);
    }
}
