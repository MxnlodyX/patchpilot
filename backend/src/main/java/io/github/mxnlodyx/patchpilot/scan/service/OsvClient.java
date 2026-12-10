package io.github.mxnlodyx.patchpilot.scan.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.github.mxnlodyx.patchpilot.scan.dto.ScanFinding;
import io.github.mxnlodyx.patchpilot.scan.service.NpmLockfileParser.Dependency;
import tools.jackson.databind.JsonNode;

@Component
class OsvClient {
    private static final int BATCH_SIZE = 100;
    private static final int MAX_PAGES_PER_BATCH = 10;
    private final RestClient client;

    OsvClient(RestClient.Builder builder) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(15));
        client = builder.baseUrl("https://api.osv.dev").requestFactory(factory).build();
    }

    List<ScanFinding> findNpmAdvisories(List<Dependency> dependencies) {
        var findings = new LinkedHashSet<ScanFinding>();
        var queries = dependencies.stream()
                .map(dependency -> new Query(new OsvPackage("npm", dependency.name()), dependency.version(), null))
                .toList();
        for (int start = 0; start < queries.size(); start += BATCH_SIZE) {
            queryBatch(queries.subList(start, Math.min(start + BATCH_SIZE, queries.size())), findings);
        }
        return List.copyOf(findings);
    }

    private void queryBatch(List<Query> pending, Set<ScanFinding> findings) {
        for (int page = 0; !pending.isEmpty(); page++) {
            if (page == MAX_PAGES_PER_BATCH) {
                throw new RestClientException("OSV pagination limit exceeded");
            }
            BatchResponse response = client.post().uri("/v1/querybatch")
                    .body(new BatchRequest(pending)).retrieve().body(BatchResponse.class);
            if (response == null || response.results() == null || response.results().size() != pending.size()) {
                throw new RestClientException("OSV returned an invalid batch response");
            }

            var nextPage = new ArrayList<Query>();
            for (int i = 0; i < pending.size(); i++) {
                Query query = pending.get(i);
                Result result = response.results().get(i);
                if (result == null) {
                    throw new RestClientException("OSV returned an empty batch result");
                }
                if (result.vulns() != null) {
                    for (Advisory advisory : result.vulns()) {
                        if (advisory == null || advisory.id() == null || advisory.id().isBlank()) {
                            throw new RestClientException("OSV returned an advisory without an ID");
                        }
                        findings.add(new ScanFinding(advisory.id(), query.osvPackage().ecosystem(),
                                query.osvPackage().name(), query.version()));
                    }
                }
                if (result.nextPageToken() != null && !result.nextPageToken().isBlank()) {
                    nextPage.add(new Query(query.osvPackage(), query.version(), result.nextPageToken()));
                }
            }
            pending = nextPage;
        }
    }

    List<String> findNpmFixedVersions(String advisoryId, String packageName) {
        JsonNode advisory = client.get().uri("/v1/vulns/{id}", advisoryId).retrieve().body(JsonNode.class);
        if (advisory == null || !advisory.isObject()) {
            throw new RestClientException("OSV returned an invalid advisory");
        }

        var versions = new LinkedHashSet<String>();
        for (JsonNode affected : advisory.path("affected")) {
            JsonNode pkg = affected.path("package");
            if (!"npm".equals(pkg.path("ecosystem").asText()) || !packageName.equals(pkg.path("name").asText())) {
                continue;
            }

            for (JsonNode range : affected.path("ranges")) {
                String type = range.path("type").asText();
                if (!"SEMVER".equals(type) && !"ECOSYSTEM".equals(type)) {
                    continue;
                }

                for (JsonNode event : range.path("events")) {
                    if (event.path("fixed").isTextual()) {
                        versions.add(event.path("fixed").asText());
                    }
                }
            }
        }
        return List.copyOf(versions);
    }

    private record OsvPackage(String ecosystem, String name) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record Query(@JsonProperty("package") OsvPackage osvPackage, String version,
                         @JsonProperty("page_token") String pageToken) {}
    private record BatchRequest(List<Query> queries) {}
    private record BatchResponse(List<Result> results) {}
    private record Result(List<Advisory> vulns, @JsonProperty("next_page_token") String nextPageToken) {}
    private record Advisory(String id) {}
}
