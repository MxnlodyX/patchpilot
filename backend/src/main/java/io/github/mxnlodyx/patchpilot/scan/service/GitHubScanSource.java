package io.github.mxnlodyx.patchpilot.scan.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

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
    private static final int MAX_LOCKFILE_BYTES = 5 * 1024 * 1024;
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
        List<String> lockfiles = tree.tree().stream()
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

    JsonNode readLockfile(Snapshot snapshot, String path, String accessToken) {
        byte[] contents = client.get()
                .uri(builder -> builder.pathSegment("repos", snapshot.owner(), snapshot.repository(), "contents")
                        .pathSegment(path.split("/")).queryParam("ref", snapshot.sha()).build())
                .headers(headers -> headers.setBearerAuth(accessToken))
                .header("Accept", "application/vnd.github.raw+json")
                .exchange((request, response) -> {
                    if (response.getStatusCode().value() == 404) {
                        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                                "Could not read package-lock.json at the selected path and commit");
                    }
                    if (!response.getStatusCode().is2xxSuccessful()) {
                        throw new RestClientException("GitHub could not return the lockfile");
                    }
                    byte[] body = response.getBody().readNBytes(MAX_LOCKFILE_BYTES + 1);
                    if (body.length > MAX_LOCKFILE_BYTES) {
                        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Lockfile exceeds 5 MiB");
                    }
                    return body;
                });
        try {
            return mapper.readTree(contents);
        } catch (JacksonException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Lockfile is not valid JSON", exception);
        }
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
