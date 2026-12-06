package io.github.mxnlodyx.patchpilot.auth.dto;

import java.util.UUID;

import io.github.mxnlodyx.patchpilot.user.entity.Role;

public record UserResponse(
        UUID userId,
        Long githubId,
        String username,
        String name,
        String avatarUrl,
        Role role) {
}