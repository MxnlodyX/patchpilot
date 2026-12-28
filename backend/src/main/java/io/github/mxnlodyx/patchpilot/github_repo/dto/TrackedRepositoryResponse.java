package io.github.mxnlodyx.patchpilot.github_repo.dto;

import java.time.Instant;
import java.util.UUID;

public record TrackedRepositoryResponse(
        UUID id,
        Long githubRepoId,
        String fullName,
        Instant createdAt) {
}
