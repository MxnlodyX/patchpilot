package io.github.mxnlodyx.patchpilot.scan.dto;

import java.util.List;
import java.util.UUID;

public record ScanResponse(UUID scanId, String status, String commitSha, int dependencyCount, int findingCount,
                           String branch, List<String> lockfiles) {}
