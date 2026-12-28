package io.github.mxnlodyx.patchpilot.scan.dto;

import java.time.Instant;
import java.util.UUID;

public record ScanSummary(UUID id, String repository, String branch, String commitSha, String status,
                          Instant createdAt, long findingCount) {}
