package io.github.mxnlodyx.patchpilot.scan.service;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.PatchSuggestionResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanFinding;
import io.github.mxnlodyx.patchpilot.scan.service.NpmLockfileParser.Dependency;

@Service
public class PatchSuggestionService {
    private static final Pattern STABLE_VERSION = Pattern.compile("(?:0|[1-9][0-9]*)(?:\\.(?:0|[1-9][0-9]*)){2}");

    private final ScanService scans;
    private final OsvClient osv;

    public PatchSuggestionService(ScanService scans, OsvClient osv) {
        this.scans = scans;
        this.osv = osv;
    }

    public List<PatchSuggestionResponse> patchSuggestion(UUID scanId, UUID userId) {
        return findSuggestions(scanId, userId, key -> true);
    }

    List<PatchSuggestionResponse> patchSuggestionsFor(UUID scanId, UUID userId, Set<Dependency> dependencies) {
        return findSuggestions(scanId, userId, key -> "npm".equals(key.ecosystem())
                && dependencies.contains(new Dependency(key.packageName(), key.installedVersion())));
    }

    private List<PatchSuggestionResponse> findSuggestions(UUID scanId, UUID userId, Predicate<PackageVersion> include) {
        var scan = scans.summary(scanId, userId);
        if (!"COMPLETED".equals(scan.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scan is not completed yet");
        }
        Map<PackageVersion, Set<String>> advisoriesByPackage = new LinkedHashMap<>();

        for (var finding : scans.findings(scanId, userId)) {
            var key = new PackageVersion(finding.ecosystem(), finding.packageName(), finding.installedVersion());

            if (include.test(key)) {
                advisoriesByPackage.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(finding.advisoryId());
            }
        }

        var suggestions = new ArrayList<PatchSuggestionResponse>();
        try {
            for (var entry : advisoriesByPackage.entrySet()) {
                var key = entry.getKey();
                var advisoryIds = entry.getValue();
                suggestions.add(new PatchSuggestionResponse(
                        key.ecosystem(), key.packageName(), key.installedVersion(),
                        List.copyOf(advisoryIds), suggestNpmVersion(key, advisoryIds)));
            }
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not verify patch suggestions with OSV",
                    exception);
        }
        return suggestions;
    }

    private String suggestNpmVersion(PackageVersion key, Set<String> advisoryIds) {
        if (!"npm".equals(key.ecosystem()) || !STABLE_VERSION.matcher(key.installedVersion()).matches()) {
            return null;
        }

        List<Dependency> candidates = advisoryIds.stream()
                .flatMap(id -> osv.findNpmFixedVersions(id, key.packageName()).stream())
                .distinct()
                .filter(version -> STABLE_VERSION.matcher(version).matches())
                .filter(version -> compareStableVersions(version, key.installedVersion()) > 0)
                .sorted(PatchSuggestionService::compareStableVersions)
                .map(version -> new Dependency(key.packageName(), version))
                .toList();

        Set<String> affectedVersions = osv.findNpmAdvisories(candidates).stream()
                .map(ScanFinding::installedVersion)
                .collect(Collectors.toSet());
        return candidates.stream()
                .map(Dependency::version)
                .filter(version -> !affectedVersions.contains(version))
                .findFirst()
                .orElse(null);
    }

    private static int compareStableVersions(String left, String right) {
        String[] leftParts = left.split("\\.");
        String[] rightParts = right.split("\\.");
        for (int i = 0; i < leftParts.length; i++) {
            int order = new BigInteger(leftParts[i]).compareTo(new BigInteger(rightParts[i]));
            if (order != 0) {
                return order;
            }
        }
        return 0;
    }

    private record PackageVersion(String ecosystem, String packageName, String installedVersion) {}
}
