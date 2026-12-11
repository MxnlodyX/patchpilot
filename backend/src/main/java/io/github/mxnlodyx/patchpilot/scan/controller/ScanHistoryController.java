package io.github.mxnlodyx.patchpilot.scan.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.PatchSuggestionResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanFinding;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanSummary;
import io.github.mxnlodyx.patchpilot.scan.service.PatchSuggestionService;
import io.github.mxnlodyx.patchpilot.scan.service.ScanService;

@RestController
@RequestMapping("/api/scans")
class ScanHistoryController {
    private final ScanService scans;
    private final PatchSuggestionService patchSuggestionService;

    ScanHistoryController(ScanService scans, PatchSuggestionService patchSuggestionService) {
        this.scans = scans;
        this.patchSuggestionService = patchSuggestionService;
    }

    @GetMapping
    List<ScanSummary> history(@AuthenticationPrincipal OAuth2User principal,
            @RequestParam(name = "limit", defaultValue = "25") int limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        if (limit < 1 || limit > 51 || offset < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid scan history page");
        }
        return scans.history(UUID.fromString(principal.getAttribute("userId")), limit, offset);
    }

    @GetMapping("/{scanId}")
    ScanDetails details(@AuthenticationPrincipal OAuth2User principal, @PathVariable("scanId") UUID scanId) {
        UUID userId = UUID.fromString(principal.getAttribute("userId"));
        ScanSummary scan = scans.summary(scanId, userId);
        return new ScanDetails(scan, scans.findings(scanId, userId));
    }

    @GetMapping("/{scanId}/patch_suggestions")
    List<PatchSuggestionResponse> patchSuggestions(@PathVariable("scanId") UUID scanId, @AuthenticationPrincipal OAuth2User principal) {
        UUID userId = UUID.fromString(principal.getAttribute("userId"));
        return patchSuggestionService.patchSuggestion(scanId, userId);
    }

    record ScanDetails(ScanSummary scan, List<ScanFinding> findings) {}
}
