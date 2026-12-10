package io.github.mxnlodyx.patchpilot.scan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.Upgrade;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchResponse.FileChange;
import io.github.mxnlodyx.patchpilot.scan.service.GitHubScanSource.Snapshot;
import tools.jackson.databind.json.JsonMapper;

class GitHubPatchPublisherTest {
    @TempDir Path directory;

    @Test
    void rejectsAStalePreviewBeforeCreatingAnyGitObjects() {
        var source = mock(GitHubScanSource.class);
        var preview = new BatchPatchResponse("example/repo", "main", "a".repeat(40), List.of(), List.of(), List.of(), List.of());
        when(source.resolveSnapshot(42, "main", "user-token"))
                .thenReturn(new Snapshot("example", "repo", "main", "b".repeat(40), "c".repeat(40)));
        var builder = RestClient.builder().requestInterceptor((request, body, execution) -> {
            assertThat(request.getMethod().name()).isEqualTo("GET");
            assertThat(request.getURI().getPath()).isEqualTo("/repositories/42");
            return json("{\"permissions\":{\"push\":true}}", HttpStatus.OK);
        });
        var github = new GitHubPatchPublisher(builder, source, "123", "");

        assertThatThrownBy(() -> github.publish(42, UUID.randomUUID(), preview, "user-token"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409").hasMessageContaining("branch has changed");
    }

    @Test
    void publishesOneCommitWithTheReviewedFilesAndReusesThePullOnRetry() throws Exception {
        var pair = KeyPairGenerator.getInstance("RSA").generateKeyPair();
        Path key = Files.writeString(directory.resolve("app.pem"), "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(pair.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n");
        var scanId = UUID.randomUUID();
        var snapshot = new Snapshot("example", "repo", "feature/base", "a".repeat(40), "b".repeat(40));
        var preview = new BatchPatchResponse("example/repo", snapshot.branch(), snapshot.sha(),
                List.of(new Upgrade("example", "1.0.0", "1.0.1", "package-lock.json")), List.of(),
                List.of(new FileChange("package.json", "old manifest", "new manifest"),
                        new FileChange("package-lock.json", "old lock", "new lock")), List.of());
        String commit = "c".repeat(40);
        String tree = "d".repeat(40);
        String branch = "patchpilot/npm-" + scanId + "-" + preview.previewFingerprint().substring(0, 16);
        String pull = """
                {"number":17,"html_url":"https://github.com/example/repo/pull/17","state":"open"}
                """;
        var source = mock(GitHubScanSource.class);
        when(source.resolveSnapshot(42, snapshot.branch(), "user-token")).thenReturn(snapshot);
        when(source.resolveSnapshot(42, branch, "app-token")).thenReturn(new Snapshot("example", "repo", branch, commit, tree));
        when(source.regularFileModes(snapshot, Set.of("package.json", "package-lock.json"), "user-token"))
                .thenReturn(Map.of("package.json", "100644", "package-lock.json", "100644"));
        var posts = new ArrayList<String>();
        var mapper = new JsonMapper();
        var builder = RestClient.builder().requestInterceptor((request, body, execution) -> {
            String path = request.getURI().getPath();
            String auth = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            var json = body.length == 0 ? mapper.createObjectNode() : mapper.readTree(body);
            if (request.getMethod().name().equals("POST")) posts.add(path);
            return switch (path) {
                case "/repositories/42" -> {
                    assertThat(auth).isEqualTo("Bearer user-token");
                    yield json("{\"permissions\":{\"push\":true}}", HttpStatus.OK);
                }
                case "/repos/example/repo/installation" -> {
                    assertThat(auth).startsWith("Bearer ");
                    String[] jwt = auth.substring(7).split("\\.");
                    try {
                        var signature = Signature.getInstance("SHA256withRSA");
                        signature.initVerify(pair.getPublic());
                        signature.update((jwt[0] + "." + jwt[1]).getBytes(StandardCharsets.UTF_8));
                        assertThat(signature.verify(Base64.getUrlDecoder().decode(jwt[2]))).isTrue();
                    } catch (java.security.GeneralSecurityException exception) {
                        throw new AssertionError(exception);
                    }
                    yield json("{\"id\":9}", HttpStatus.OK);
                }
                case "/app/installations/9/access_tokens" -> {
                    assertThat(json.path("repository_ids").path(0).asLong()).isEqualTo(42);
                    assertThat(json.path("permissions").path("contents").asText()).isEqualTo("write");
                    yield json("{\"token\":\"app-token\"}", HttpStatus.CREATED);
                }
                case "/repos/example/repo/git/trees" -> {
                    assertThat(auth).isEqualTo("Bearer app-token");
                    assertThat(json.path("base_tree").asText()).isEqualTo(snapshot.treeSha());
                    assertThat(json.path("tree").path(0).path("content").asText()).isEqualTo("new manifest");
                    assertThat(json.path("tree").path(1).path("content").asText()).isEqualTo("new lock");
                    yield json("{\"sha\":\"" + tree + "\"}", HttpStatus.CREATED);
                }
                case "/repos/example/repo/git/commits" -> {
                    assertThat(json.path("parents").path(0).asText()).isEqualTo(snapshot.sha());
                    yield json("{\"sha\":\"" + commit + "\"}", HttpStatus.CREATED);
                }
                case "/repos/example/repo/git/refs" -> {
                    assertThat(json.path("ref").asText()).isEqualTo("refs/heads/" + branch);
                    yield posts.stream().filter(path::equals).count() == 1
                            ? json("{}", HttpStatus.CREATED) : json("{}", HttpStatus.UNPROCESSABLE_ENTITY);
                }
                case "/repos/example/repo/pulls" -> {
                    if (request.getMethod().name().equals("POST")) {
                        assertThat(json.path("base").asText()).isEqualTo(snapshot.branch());
                        assertThat(json.path("head").asText()).isEqualTo(branch);
                        yield json(pull, HttpStatus.CREATED);
                    }
                    yield json(posts.contains(path) ? "[" + pull + "]" : "[]", HttpStatus.OK);
                }
                default -> {
                    if (!path.equals("/repos/example/repo/git/commits/" + commit)) {
                        throw new AssertionError("Unexpected GitHub request " + path);
                    }
                    yield json("{\"parents\":[{\"sha\":\"" + snapshot.sha() + "\"}]}", HttpStatus.OK);
                }
            };
        });
        var github = new GitHubPatchPublisher(builder, source, "123", key.toString());

        assertThat(github.publish(42, scanId, preview, "user-token").number()).isEqualTo(17);
        assertThat(github.publish(42, scanId, preview, "user-token").number()).isEqualTo(17);
        assertThat(posts.stream().filter("/repos/example/repo/pulls"::equals).count()).isEqualTo(1);
    }

    private MockClientHttpResponse json(String body, HttpStatus status) {
        var response = new MockClientHttpResponse(body.getBytes(StandardCharsets.UTF_8), status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response;
    }
}
