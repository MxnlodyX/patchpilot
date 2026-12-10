package io.github.mxnlodyx.patchpilot.scan.service;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchPreviewRequest.Selection;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchPullRequestResponse;
import io.github.mxnlodyx.patchpilot.scan.repository.ScanRepository;

@Service
public class PatchPullRequestService {
    private final VerifiedPatchPreviews previews;
    private final GitHubPatchPublisher github;
    private final ScanRepository scans;

    PatchPullRequestService(VerifiedPatchPreviews previews, GitHubPatchPublisher github, ScanRepository scans) {
        this.previews = previews;
        this.github = github;
        this.scans = scans;
    }

    public void rememberPreview(UUID scanId, UUID userId, List<Selection> selection, BatchPatchResponse preview) {
        previews.save(scanId, userId, selection, preview);
    }

    public PatchPullRequestResponse create(UUID scanId, UUID userId, List<Selection> dependencies,
            String fingerprint, String token) {
        var preview = previews.find(scanId, userId, dependencies, fingerprint).orElseThrow(() -> {
            var exception = new ResponseStatusException(HttpStatus.CONFLICT,
                    "This patch preview is no longer available. Generate and review a new preview.");
            exception.getBody().setProperty("code", "PATCH_PREVIEW_UNAVAILABLE");
            return exception;
        });
        long repoId = scans.findGithubRepositoryId(scanId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Scan not found"));
        var pull = github.publish(repoId, scanId, preview, token);
        var trackable = preview.upgrades().stream().filter(upgrade -> preview.skipped().stream().noneMatch(skipped ->
                upgrade.packageName().equals(skipped.packageName()) && upgrade.installedVersion().equals(skipped.installedVersion())))
                .distinct().toList();
        scans.recordPatchPullRequest(scanId, userId, preview.branch(), pull, trackable);
        return pull;
    }
}
