package io.github.mxnlodyx.patchpilot.scan.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Collection;
import java.util.stream.Collectors;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.github.mxnlodyx.patchpilot.scan.dto.BranchListResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
class GitHubScanSource {
    private static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    private final RestClient client;
    private final ObjectMapper mapper;

    GitHubScanSource(RestClient.Builder builder, ObjectMapper mapper) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(15));
        client = builder.baseUrl("https://api.github.com").requestFactory(factory).build();
        this.mapper = mapper;
    }

    BranchListResponse listBranches(long githubRepoId, String accessToken) {
        RepositoryLocation repository = repositoryLocation(githubRepoId, accessToken);
        var branches = new ArrayList<String>();
        for (int page = 1; ; page++) {
            var response = client.get()
                    .uri("/repos/{owner}/{repo}/branches?per_page=100&page={page}",
                            repository.owner(), repository.name(), page)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve().toEntity(new ParameterizedTypeReference<List<BranchDetails>>() {});
            if (response.getBody() == null) {
                throw new RestClientException("GitHub returned an empty branch response");
            }
            response.getBody().forEach(branch -> branches.add(branch.name()));
            if (response.getHeaders().getOrEmpty(HttpHeaders.LINK).stream()
                    .noneMatch(link -> link.contains("rel=\"next\""))) {
                return new BranchListResponse(repository.defaultBranch(), List.copyOf(branches));
            }
        }
    }

    Snapshot resolveSnapshot(long githubRepoId, String requestedBranch, String accessToken) {
        RepositoryLocation repository = repositoryLocation(githubRepoId, accessToken);
        String branch = requestedBranch == null ? repository.defaultBranch() : requestedBranch;
        BranchDetails details;
        try {
            details = client.get().uri("/repos/{owner}/{repo}/branches/{branch}",
                            repository.owner(), repository.name(), branch)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve().body(BranchDetails.class);
        } catch (HttpClientErrorException.NotFound exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Branch not found on GitHub", exception);
        }

        if (details == null || !branch.equals(details.name()) || details.commit() == null
                || details.commit().sha() == null || !details.commit().sha().matches("[a-f0-9]{40,64}")) {
            throw new RestClientException("GitHub did not return the branch commit");
        }
        BranchCommit commit = details.commit();
        String treeSha = commit.commit() == null || commit.commit().tree() == null ? null : commit.commit().tree().sha();
        return new Snapshot(repository.owner(), repository.name(), branch, commit.sha(), treeSha);
    }

    private RepositoryLocation repositoryLocation(long githubRepoId, String accessToken) {
        RepositoryMetadata repository = client.get().uri("/repositories/{id}", githubRepoId)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve().body(RepositoryMetadata.class);
        if (repository == null || repository.fullName() == null || repository.defaultBranch() == null) {
            throw new RestClientException("GitHub did not return repository metadata");
        }
        String[] fullName = repository.fullName().split("/", -1);
        if (fullName.length != 2 || fullName[0].isBlank() || fullName[1].isBlank()) {
            throw new RestClientException("GitHub returned an invalid repository name");
        }

        return new RepositoryLocation(fullName[0], fullName[1], repository.defaultBranch());
    }

    List<String> findLockfiles(Snapshot snapshot, String accessToken) {
        var lockfiles = treeEntries(snapshot, accessToken).stream()
                .filter(entry -> "blob".equals(entry.type()) && !"120000".equals(entry.mode()))
                .map(TreeEntry::path)
                .filter(path -> path.equals("package-lock.json") || path.endsWith("/package-lock.json"))
                .filter(path -> !path.startsWith("node_modules/") && !path.contains("/node_modules/"))
                .sorted().toList();
        if (lockfiles.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "No package-lock.json found on the selected branch");
        }
        return lockfiles;
    }

    Map<String, String> regularFileModes(Snapshot snapshot, Collection<String> paths, String accessToken) {
        var modes = treeEntries(snapshot, accessToken).stream().filter(entry -> paths.contains(entry.path())
                && "blob".equals(entry.type()) && ("100644".equals(entry.mode()) || "100755".equals(entry.mode())))
                .collect(Collectors.toMap(TreeEntry::path, TreeEntry::mode));
        if (modes.size() != paths.size()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Patch files must be regular files on the scanned branch");
        }
        return modes;
    }

    private List<TreeEntry> treeEntries(Snapshot snapshot, String accessToken) {
        if (snapshot.treeSha() == null || !snapshot.treeSha().matches("[a-f0-9]{40,64}")) {
            throw new RestClientException("GitHub did not return the commit tree");
        }
        GitTree tree = client.get()
                .uri("/repos/{owner}/{repo}/git/trees/{tree}?recursive=1",
                        snapshot.owner(), snapshot.repository(), snapshot.treeSha())
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve().body(GitTree.class);
        if (tree == null || tree.tree() == null) {
            throw new RestClientException("GitHub did not return the repository files");
        }
        if (tree.truncated()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "GitHub could not list the whole repository. Enter a package-lock.json path to scan.");
        }
        return tree.tree();
    }

    JsonNode readLockfile(Snapshot snapshot, String path, String accessToken) {
        try {
            return mapper.readTree(readFile(snapshot, path, accessToken));
        } catch (JacksonException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Lockfile is not valid JSON", exception);
        }
    }

    String readFile(Snapshot snapshot, String path, String accessToken) {
        return findFile(snapshot, path, accessToken)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "Could not read " + path + " at the selected commit"));
    }

    Optional<String> findFile(Snapshot snapshot, String path, String accessToken) {
        return client.get()
                .uri(builder -> {
                    var segments = path.split("/");
                    var values = new ArrayList<>(List.of(snapshot.owner(), snapshot.repository()));
                    builder.pathSegment("repos", "{owner}", "{repository}", "contents");
                    for (int i = 0; i < segments.length; i++) {
                        builder.pathSegment("{segment" + i + "}");
                        values.add(segments[i]);
                    }
                    return builder.queryParam("ref", snapshot.sha()).build(values.toArray());
                })
                .headers(headers -> headers.setBearerAuth(accessToken))
                .header("Accept", "application/vnd.github.raw+json")
                .exchange((request, response) -> {
                    if (response.getStatusCode().value() == 404) {
                        return Optional.empty();
                    }
                    if (!response.getStatusCode().is2xxSuccessful()) {
                        throw new RestClientException("GitHub could not return the requested file");
                    }
                    byte[] body = response.getBody().readNBytes(MAX_FILE_BYTES + 1);
                    if (body.length > MAX_FILE_BYTES) {
                        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Requested file exceeds 5 MiB");
                    }
                    return Optional.of(new String(body, StandardCharsets.UTF_8));
                });
    }

    record Snapshot(String owner, String repository, String branch, String sha, String treeSha) {}
    private record RepositoryLocation(String owner, String name, String defaultBranch) {}
    private record RepositoryMetadata(@JsonProperty("full_name") String fullName,
                                      @JsonProperty("default_branch") String defaultBranch) {}
    private record BranchDetails(String name, BranchCommit commit) {}
    private record BranchCommit(String sha, CommitDetails commit) {}
    private record CommitDetails(TreeRef tree) {}
    private record TreeRef(String sha) {}
    private record GitTree(List<TreeEntry> tree, boolean truncated) {}
    private record TreeEntry(String path, String type, String mode) {}
}
