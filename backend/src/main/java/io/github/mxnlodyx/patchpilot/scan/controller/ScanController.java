package io.github.mxnlodyx.patchpilot.scan.controller;

import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.BranchListResponse;
import io.github.mxnlodyx.patchpilot.scan.service.ScanService;

@RestController
class ScanController {
    private static final Pattern LOCKFILE_PATH = Pattern.compile("(?:[a-zA-Z0-9._-]+/)*package-lock\\.json");
    private final ScanService scanService;

    ScanController(ScanService scanService) {
        this.scanService = scanService;
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> handleScanError(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(exception.getBody());
    }

    @GetMapping("/api/github/repositories/{trackedRepositoryId}/branches")
    BranchListResponse branches(@PathVariable("trackedRepositoryId") UUID trackedRepositoryId,
            @AuthenticationPrincipal OAuth2User principal,
            @RegisteredOAuth2AuthorizedClient("github") OAuth2AuthorizedClient githubClient) {
        UUID userId = UUID.fromString(principal.getAttribute("userId"));
        return scanService.listBranches(trackedRepositoryId, userId, githubClient.getAccessToken().getTokenValue());
    }

    @PostMapping("/api/github/repositories/{trackedRepositoryId}/scans")
    ResponseEntity<?> scan(@PathVariable("trackedRepositoryId") UUID trackedRepositoryId,
            @RequestParam(name = "branch", required = false) String branch,
            @RequestParam(name = "path", required = false) String path,
            @RequestParam(name = "background", defaultValue = "false") boolean background,
            @AuthenticationPrincipal OAuth2User principal,
            @RegisteredOAuth2AuthorizedClient("github") OAuth2AuthorizedClient githubClient) {
        if (branch != null && branch.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a GitHub branch to scan");
        }
        if (path != null && (!LOCKFILE_PATH.matcher(path).matches() || path.startsWith("./") || path.startsWith("../")
                || path.contains("/./") || path.contains("/../"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a relative package-lock.json path");
        }
        UUID userId = UUID.fromString(principal.getAttribute("userId"));
        String accessToken = githubClient.getAccessToken().getTokenValue();
        if (background) {
            UUID scanId = scanService.startInBackground(trackedRepositoryId, userId, branch, path, accessToken);
            return ResponseEntity.accepted().body(new ScanAccepted(scanId));
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(scanService.scan(trackedRepositoryId, userId, branch, path, accessToken));
    }

    record ScanAccepted(UUID scanId) {}
}
