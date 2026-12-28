package io.github.mxnlodyx.patchpilot.scan.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

class GitHubScanSourceTest {
    private static final String COMMIT_SHA = "a".repeat(40);
    private static final String TREE_SHA = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    @Test
    void discoversAndReadsLockfilesFromTheSelectedBranchCommit() {
        var requests = new ArrayList<String>();
        var builder = RestClient.builder().requestInterceptor((request, body, execution) -> {
            String resource = request.getURI().getRawPath();
            requests.add(resource);
            return switch (resource) {
                case "/repositories/42" -> json("""
                        {"full_name":"octocat/project","default_branch":"main"}
                        """);
                case "/repos/octocat/project/branches/feature%2Fdeps" -> json("""
                        {"name":"feature/deps","commit":{"sha":"%s","commit":{"tree":{"sha":"%s"}}}}
                        """.formatted(COMMIT_SHA, TREE_SHA));
                case "/repos/octocat/project/git/trees/" + TREE_SHA -> {
                    assertThat(request.getURI().getRawQuery()).isEqualTo("recursive=1");
                    yield json("""
                            {"truncated":false,"tree":[
                              {"path":"apps/web/package-lock.json","type":"blob","mode":"100644"},
                              {"path":"package-lock.json","type":"blob","mode":"100644"},
                              {"path":"node_modules/local/package-lock.json","type":"blob","mode":"100644"},
                              {"path":"old/package-lock.json","type":"blob","mode":"120000"},
                              {"path":"package.json","type":"blob","mode":"100644"}
                            ]}
                            """);
                }
                case "/repos/octocat/project/contents/apps/web/package-lock.json" -> {
                    assertThat(request.getURI().getRawQuery()).isEqualTo("ref=" + COMMIT_SHA);
                    yield json("""
                            {"lockfileVersion":3,"packages":{}}
                            """);
                }
                default -> throw new AssertionError("Unexpected endpoint: " + resource);
            };
        });
        var github = new GitHubScanSource(builder, new JsonMapper());

        var snapshot = github.resolveSnapshot(42, "feature/deps", "test-token");
        assertThat(snapshot.branch()).isEqualTo("feature/deps");
        assertThat(github.findLockfiles(snapshot, "test-token"))
                .containsExactly("apps/web/package-lock.json", "package-lock.json");
        assertThat(github.readLockfile(snapshot, "apps/web/package-lock.json", "test-token")
                .path("lockfileVersion").asInt()).isEqualTo(3);
        assertThat(requests).hasSize(4);
    }

    @Test
    void followsBranchPaginationWithoutChangingTheDefaultBranch() {
        var builder = RestClient.builder().requestInterceptor((request, body, execution) -> {
            if (request.getURI().getPath().equals("/repositories/42")) {
                return json("""
                        {"full_name":"octocat/project","default_branch":"main"}
                        """);
            }
            return switch (request.getURI().getQuery()) {
                case "per_page=100&page=1" -> {
                    var response = json("""
                            [{"name":"feature/deps"}]
                            """);
                    response.getHeaders().add(HttpHeaders.LINK, "<https://api.github.com/example?page=2>; rel=\"next\"");
                    yield response;
                }
                case "per_page=100&page=2" -> json("""
                        [{"name":"main"}]
                        """);
                default -> throw new AssertionError("Unexpected branch page");
            };
        });
        var github = new GitHubScanSource(builder, new JsonMapper());

        var branches = github.listBranches(42, "test-token");
        assertThat(branches.defaultBranch()).isEqualTo("main");
        assertThat(branches.branches()).containsExactly("feature/deps", "main");
    }

    private MockClientHttpResponse json(String body) {
        var response = new MockClientHttpResponse(body.getBytes(StandardCharsets.UTF_8), HttpStatus.OK);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response;
    }
}
