package io.github.mxnlodyx.patchpilot.scan.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchPullRequestResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchResponse.FileChange;
import tools.jackson.databind.JsonNode;

@Component
class GitHubPatchPublisher {
    private final RestClient client;
    private final GitHubScanSource github;
    private final String appId;
    private final String keyPath;

    GitHubPatchPublisher(RestClient.Builder builder, GitHubScanSource github,
            @Value("${PATCHPILOT_GITHUB_APP_ID:}") String appId,
            @Value("${PATCHPILOT_GITHUB_APP_PRIVATE_KEY_FILE:}") String keyPath) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.client = builder.baseUrl("https://api.github.com").requestFactory(factory)
                .defaultHeader("Accept", "application/vnd.github+json").build();
        this.github = github;
        this.appId = appId;
        this.keyPath = keyPath;
    }

    PatchPullRequestResponse publish(long repoId, UUID scanId, BatchPatchResponse preview, String userToken) {
        try {
            var repo = client.get().uri("/repositories/{id}", repoId)
                    .headers(headers -> headers.setBearerAuth(userToken)).retrieve().body(JsonNode.class);
            if (repo == null || !repo.path("permissions").path("push").asBoolean(false)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You need write access to this repository to open a patch PR");
            }
            var snapshot = github.resolveSnapshot(repoId, preview.branch(), userToken);
            if (!snapshot.sha().equals(preview.baseCommitSha())
                    || !(snapshot.owner() + "/" + snapshot.repository()).equals(preview.repository())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The branch has changed. Run a new scan first.");
            }
            String token = installationToken(repoId, snapshot.owner(), snapshot.repository());
            String branch = "patchpilot/npm-" + scanId + "-" + preview.previewFingerprint().substring(0, 16);
            var paths = preview.files().stream().map(FileChange::path).collect(Collectors.toSet());
            var modes = github.regularFileModes(snapshot, paths, userToken);
            var entries = preview.files().stream()
                    .filter(file -> !file.before().equals(file.after()))
                    .map(file -> Map.of("path", file.path(), "mode", modes.get(file.path()), "type", "blob", "content", file.after()))
                    .toList();
            String treeSha = requiredText(post("/git/trees", Map.of("base_tree", snapshot.treeSha(), "tree", entries),
                    snapshot, token), "sha");

            String commit = requiredText(post("/git/commits", Map.of("message", "chore: patch npm dependencies",
                    "tree", treeSha, "parents", List.of(snapshot.sha())), snapshot, token), "sha");
            try {
                post("/git/refs", Map.of("ref", "refs/heads/" + branch, "sha", commit), snapshot, token);
            } catch (HttpClientErrorException exception) {
                if (exception.getStatusCode().value() != 422 && exception.getStatusCode().value() != 409) throw exception;
                verifyExistingBranch(repoId, branch, treeSha, snapshot.sha(), token);
            }

            var existing = existingPull(snapshot, branch, token);
            if (existing != null) return existing;
            String summary = preview.upgrades().stream()
                    .map(upgrade -> "- " + upgrade.packageName() + " " + upgrade.installedVersion().replaceAll("[\\p{Cntrl}`<>]", "")
                            + " → " + upgrade.targetVersion())
                    .distinct().collect(Collectors.joining("\n"));
            try {
                return response(post("/pulls", Map.of("title", "chore: patch npm dependencies", "head", branch,
                        "base", snapshot.branch(), "body", "Dependency upgrades verified in PatchPilot.\n\n" + summary),
                        snapshot, token), branch);
            } catch (HttpClientErrorException exception) {
                if (exception.getStatusCode().value() == 422) {
                    existing = existingPull(snapshot, branch, token);
                    if (existing != null) return existing;
                }
                throw exception;
            }
        } catch (HttpClientErrorException exception) {
            if (exception.getStatusCode().value() == 403 || exception.getStatusCode().value() == 404) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Check your repository access and install the PatchPilot GitHub App with Contents and Pull requests write permissions");
            }
            if (exception.getStatusCode().value() == 422) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "GitHub rejected the patch branch or pull request. Check the repository rules.");
            }
            throw githubUnavailable();
        } catch (RestClientException exception) {
            throw githubUnavailable();
        }
    }

    private void verifyExistingBranch(long repoId, String branch, String tree, String parent, String token) {
        var head = github.resolveSnapshot(repoId, branch, token);
        var commit = client.get().uri("/repos/{owner}/{repo}/git/commits/{sha}", head.owner(), head.repository(), head.sha())
                .headers(headers -> headers.setBearerAuth(token)).retrieve().body(JsonNode.class);
        if (commit == null || !tree.equals(head.treeSha()) || commit.path("parents").size() != 1
                || !parent.equals(commit.path("parents").path(0).path("sha").asText())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The patch branch already exists with different changes");
        }
    }

    private PatchPullRequestResponse existingPull(GitHubScanSource.Snapshot snapshot, String branch, String token) {
        var pulls = client.get()
                .uri("/repos/{owner}/{repo}/pulls?state=all&head={head}&base={base}",
                        snapshot.owner(), snapshot.repository(), snapshot.owner() + ":" + branch, snapshot.branch())
                .headers(headers -> headers.setBearerAuth(token)).retrieve().body(JsonNode.class);
        return pulls != null && pulls.isArray() && !pulls.isEmpty() ? response(pulls.path(0), branch) : null;
    }

    private PatchPullRequestResponse response(JsonNode pull, String branch) {
        String url = requiredText(pull, "html_url");
        long number = pull.path("number").asLong();
        if (number <= 0 || !url.startsWith("https://github.com/")) throw githubUnavailable();
        String status = pull.path("merged_at").isTextual() ? "MERGED"
                : "closed".equals(pull.path("state").asText()) ? "CLOSED" : "OPEN";
        return new PatchPullRequestResponse(number, url, branch, status);
    }

    private JsonNode post(String path, Object body, GitHubScanSource.Snapshot snapshot, String token) {
        return client.post().uri("/repos/{owner}/{repo}" + path, snapshot.owner(), snapshot.repository())
                .headers(headers -> headers.setBearerAuth(token)).body(body).retrieve().body(JsonNode.class);
    }

    private String installationToken(long repoId, String owner, String repo) {
        String jwt = appJwt();
        var installation = client.get().uri("/repos/{owner}/{repo}/installation", owner, repo)
                .headers(headers -> headers.setBearerAuth(jwt)).retrieve().body(JsonNode.class);
        long id = installation == null ? 0 : installation.path("id").asLong();
        if (id <= 0) throw githubUnavailable();
        var access = client.post().uri("/app/installations/{id}/access_tokens", id)
                .headers(headers -> headers.setBearerAuth(jwt))
                .body(Map.of("repository_ids", List.of(repoId), "permissions", Map.of("contents", "write", "pull_requests", "write")))
                .retrieve().body(JsonNode.class);
        return requiredText(access, "token");
    }

    private String appJwt() {
        if (!appId.matches("[0-9]+") || keyPath.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "PatchPilot GitHub App is not configured");
        }
        try {
            String pem = Files.readString(Path.of(keyPath));
            boolean pkcs1 = pem.contains("BEGIN RSA PRIVATE KEY");
            byte[] key = Base64.getDecoder().decode(pem.replaceAll("-----[^\r\n]+-----|\\s+", ""));
            // Wrap GitHub's PKCS#1 signing key in the PKCS#8 PrivateKeyInfo structure required by JCA.
            if (pkcs1) {
                byte[] rsaAlgorithm = HexFormat.of().parseHex("020100300d06092a864886f70d0101010500");
                key = ByteBuffer.allocate(8 + rsaAlgorithm.length + key.length)
                        .putShort((short) 0x3082).putShort((short) (rsaAlgorithm.length + 4 + key.length))
                        .put(rsaAlgorithm).putShort((short) 0x0482).putShort((short) key.length).put(key).array();
            }
            var encoder = Base64.getUrlEncoder().withoutPadding();
            long now = Instant.now().getEpochSecond();
            String claims = "{\"iat\":" + (now - 60) + ",\"exp\":" + (now + 480) + ",\"iss\":\"" + appId + "\"}";
            String jwt = encoder.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
                    + "." + encoder.encodeToString(claims.getBytes(StandardCharsets.UTF_8));
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(key)));
            signature.update(jwt.getBytes(StandardCharsets.UTF_8));
            return jwt + "." + encoder.encodeToString(signature.sign());
        } catch (GeneralSecurityException | IOException | IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not load the PatchPilot GitHub App signing key");
        }
    }

    private String requiredText(JsonNode body, String key) {
        if (body == null || !body.path(key).isTextual() || body.path(key).asText().isBlank()) throw githubUnavailable();
        return body.path(key).asText();
    }

    private ResponseStatusException githubUnavailable() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not publish the patch on GitHub. You can retry.");
    }
}
