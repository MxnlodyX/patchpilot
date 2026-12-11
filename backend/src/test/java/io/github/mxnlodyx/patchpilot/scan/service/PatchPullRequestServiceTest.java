package io.github.mxnlodyx.patchpilot.scan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchPreviewRequest.Selection;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.Upgrade;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchPullRequestResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchResponse.FileChange;
import io.github.mxnlodyx.patchpilot.scan.repository.ScanRepository;

class PatchPullRequestServiceTest {
    private final UUID scanId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final VerifiedPatchPreviews previews = new VerifiedPatchPreviews();
    private final ScanRepository scans = mock(ScanRepository.class);
    private final GitHubPatchPublisher github = mock(GitHubPatchPublisher.class);
    private final PatchPullRequestService service = new PatchPullRequestService(previews, github, scans);
    private final List<Selection> dependencies = List.of(new Selection("example", "1.0.0"));
    private final BatchPatchResponse preview = new BatchPatchResponse("example/repo", "feature/next", "a".repeat(40),
            List.of(new Upgrade("example", "1.0.0", "1.0.1", "package-lock.json")), List.of(),
            List.of(new FileChange("package.json", "old manifest", "updated manifest"),
                    new FileChange("package-lock.json", "old lock", "updated lock")), List.of());

    @Test
    void rejectsAChangedPreviewBeforeWritingToGitHub() {
        service.rememberPreview(scanId, userId, dependencies, preview);

        assertThatThrownBy(() -> service.create(scanId, userId, dependencies, "b".repeat(64), "user-token"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        verifyNoInteractions(github, scans);
    }

    @Test
    void publishesAndRecordsTheVerifiedPreview() {
        service.rememberPreview(scanId, userId, dependencies, preview);
        when(scans.findGithubRepositoryId(scanId, userId)).thenReturn(Optional.of(42L));
        var pull = new PatchPullRequestResponse(12, "https://github.com/example/repo/pull/12", "patch-branch", "OPEN");
        when(github.publish(42L, scanId, preview, "user-token")).thenReturn(pull);

        assertThat(service.create(scanId, userId, dependencies, preview.previewFingerprint(), "user-token")).isEqualTo(pull);
        verify(scans).recordPatchPullRequest(scanId, userId, "feature/next", pull, preview.upgrades());
    }

    @Test
    void refusesPreviewsForDifferentAccountsScansAndSelections() {
        service.rememberPreview(scanId, userId, dependencies, preview);
        String fingerprint = preview.previewFingerprint();
        assertThatThrownBy(() -> service.create(scanId, UUID.randomUUID(), dependencies, fingerprint, "user-token"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        assertThatThrownBy(() -> service.create(UUID.randomUUID(), userId, dependencies, fingerprint, "user-token"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        assertThatThrownBy(() -> service.create(scanId, userId, List.of(new Selection("elsewhere", "1.0.0")),
                fingerprint, "user-token")).isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        verifyNoInteractions(github, scans);
    }

    @Test
    void tellsTheUiToRefreshAnExpiredPreview() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.EPOCH, Instant.EPOCH.plus(Duration.ofMinutes(15)));
        var expiring = new PatchPullRequestService(new VerifiedPatchPreviews(clock), github, scans);
        expiring.rememberPreview(scanId, userId, dependencies, preview);

        assertThatThrownBy(() -> expiring.create(scanId, userId, dependencies, preview.previewFingerprint(), "user-token"))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
                    assertThat(exception.getStatusCode().value()).isEqualTo(409);
                    assertThat(exception.getBody().getProperties()).containsEntry("code", "PATCH_PREVIEW_UNAVAILABLE");
                });
        verifyNoInteractions(github, scans);
    }
}
