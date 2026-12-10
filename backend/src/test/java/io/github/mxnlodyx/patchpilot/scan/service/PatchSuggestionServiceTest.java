package io.github.mxnlodyx.patchpilot.scan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.PatchSuggestionResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanFinding;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanSummary;
import tools.jackson.databind.json.JsonMapper;

class PatchSuggestionServiceTest {
    private final UUID scanId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final ScanService scans = mock(ScanService.class);

    @Test
    void verifiesFixedVersionsAndChoosesTheLowestVersionWithoutAdvisories() {
        completedScanWith(
                new ScanFinding("TEST-1", "npm", "example-package", "1.9.0"),
                new ScanFinding("TEST-2", "npm", "example-package", "1.9.0"));
        var mapper = new JsonMapper();
        var builder = RestClient.builder().requestInterceptor((request, body, execution) -> {
            return switch (request.getURI().getPath()) {
                case "/v1/vulns/TEST-1" -> json("""
                        {"affected":[
                          {"package":{"ecosystem":"npm","name":"other-package"},
                           "ranges":[{"type":"SEMVER","events":[{"fixed":"1.9.1"}]}]},
                          {"package":{"ecosystem":"npm","name":"example-package"},
                           "ranges":[{"type":"SEMVER","events":[{"introduced":"0"},{"fixed":"1.10.0"}]}]}
                        ]}
                        """);
                case "/v1/vulns/TEST-2" -> json("""
                        {"affected":[{"package":{"ecosystem":"npm","name":"example-package"},
                          "ranges":[
                            {"type":"ECOSYSTEM","events":[{"introduced":"1.12.0"},{"fixed":"1.100.0"}]},
                            {"type":"ECOSYSTEM","events":[{"introduced":"1.10.1"},{"fixed":"1.11.0"}]},
                            {"type":"ECOSYSTEM","events":[{"introduced":"1.9.0"},{"fixed":"1.10.0"}]},
                            {"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"1.8.0"}]},
                            {"type":"ECOSYSTEM","events":[{"introduced":"1.101.0"},{"fixed":"2.0.0-beta.1"}]}
                          ]}]}
                        """);
                case "/v1/querybatch" -> {
                    var versions = new ArrayList<String>();
                    for (var query : mapper.readTree(body).path("queries")) {
                        assertThat(query.path("package").path("name").asText()).isEqualTo("example-package");
                        versions.add(query.path("version").asText());
                    }
                    assertThat(versions).containsExactly("1.10.0", "1.11.0", "1.100.0");
                    yield json("""
                            {"results":[{"vulns":[{"id":"TEST-2"}]},{},{}]}
                            """);
                }
                default -> throw new AssertionError("Unexpected OSV request " + request.getURI());
            };
        });

        var service = new PatchSuggestionService(scans, new OsvClient(builder));

        assertThat(service.patchSuggestion(scanId, userId)).containsExactly(
                new PatchSuggestionResponse("npm", "example-package", "1.9.0", List.of("TEST-1", "TEST-2"), "1.11.0"));
    }

    @Test
    void reportsOsvFailureInsteadOfReturningAnUnverifiedSuggestion() {
        completedScanWith(new ScanFinding("TEST-1", "npm", "example-package", "1.9.0"));
        var builder = RestClient.builder().requestInterceptor((request, body, execution) ->
                new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE));
        var service = new PatchSuggestionService(scans, new OsvClient(builder));

        assertThatThrownBy(() -> service.patchSuggestion(scanId, userId))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    private void completedScanWith(ScanFinding... findings) {
        when(scans.summary(scanId, userId)).thenReturn(
                new ScanSummary(scanId, "example/repository", "main", "a".repeat(40), "COMPLETED",
                        Instant.EPOCH, findings.length));
        when(scans.findings(scanId, userId)).thenReturn(List.of(findings));
    }

    private MockClientHttpResponse json(String body) {
        var response = new MockClientHttpResponse(body.getBytes(StandardCharsets.UTF_8), HttpStatus.OK);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response;
    }
}
