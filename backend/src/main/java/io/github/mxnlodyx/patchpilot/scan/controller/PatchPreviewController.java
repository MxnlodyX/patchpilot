package io.github.mxnlodyx.patchpilot.scan.controller;

import java.util.UUID;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchPreviewRequest;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchPreviewRequest;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchResponse;
import io.github.mxnlodyx.patchpilot.scan.service.PatchPreviewService;
import jakarta.validation.Valid;

@RestController
class PatchPreviewController {
    private final PatchPreviewService patches;

    PatchPreviewController(PatchPreviewService patches) {
        this.patches = patches;
    }

    @PostMapping("/api/scans/{scanId}/patch-preview")
    PatchResponse preview(@PathVariable("scanId") UUID scanId,
            @Valid @RequestBody PatchPreviewRequest request,
            @AuthenticationPrincipal OAuth2User principal,
            @RegisteredOAuth2AuthorizedClient("github") OAuth2AuthorizedClient githubClient) {
        UUID userId = UUID.fromString(principal.getAttribute("userId"));
        return patches.preview(scanId, userId, request, githubClient.getAccessToken().getTokenValue());
    }

    @PostMapping("/api/scans/{scanId}/patch-previews")
    BatchPatchResponse previewSelected(@PathVariable("scanId") UUID scanId,
            @Valid @RequestBody BatchPatchPreviewRequest request,
            @AuthenticationPrincipal OAuth2User principal,
            @RegisteredOAuth2AuthorizedClient("github") OAuth2AuthorizedClient githubClient) {
        UUID userId = UUID.fromString(principal.getAttribute("userId"));
        return patches.previewSelected(scanId, userId, request.dependencies(), githubClient.getAccessToken().getTokenValue());
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> handlePreviewError(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(exception.getBody());
    }
}
