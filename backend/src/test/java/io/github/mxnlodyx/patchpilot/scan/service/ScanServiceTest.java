package io.github.mxnlodyx.patchpilot.scan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.github_repo.entity.TrackGitRepo;
import io.github.mxnlodyx.patchpilot.github_repo.repository.TrackGitRepoRepository;
import io.github.mxnlodyx.patchpilot.scan.repository.ScanRepository;
import io.github.mxnlodyx.patchpilot.scan.service.GitHubScanSource.Snapshot;

class ScanServiceTest {
    private final UUID repositoryId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final TrackGitRepoRepository repositories = mock(TrackGitRepoRepository.class);
    private final GitHubScanSource github = mock(GitHubScanSource.class);
    private final OsvClient osv = mock(OsvClient.class);
    private final ScanRepository scans = mock(ScanRepository.class);

    @BeforeEach
    void setUpRepository() {
        var repository = mock(TrackGitRepo.class);
        when(repository.getGithubRepoId()).thenReturn(42L);
        when(repositories.findByIdAndUser_Id(repositoryId, userId)).thenReturn(Optional.of(repository));
        when(scans.start(any(UUID.class), eq(repositoryId))).thenReturn(true);
    }

    @Test
    void returnsPersistedScanIdBeforeStartingRemoteWork() {
        var tasks = new ArrayDeque<Runnable>();
        var service = new ScanService(repositories, github, osv, scans, tasks::add);
        var snapshot = new Snapshot("owner", "repo", "main", "commit", "tree");
        when(github.resolveSnapshot(42L, "main", "token")).thenReturn(snapshot);
        when(github.findLockfiles(snapshot, "token")).thenReturn(List.of());

        UUID scanId = service.startInBackground(repositoryId, userId, "main", null, "token");

        verify(scans).start(scanId, repositoryId);
        verifyNoInteractions(github, osv);
        tasks.remove().run();
        verify(scans).recordCommit(scanId, "main", "commit");
        verify(scans).complete(scanId, List.of());
    }

    @Test
    void marksRejectedScanFailedSoAnotherScanCanStart() {
        var service = new ScanService(repositories, github, osv, scans, task -> {
            throw new RejectedExecutionException();
        });

        assertThatThrownBy(() -> service.startInBackground(repositoryId, userId, "main", null, "token"))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));

        var scanId = ArgumentCaptor.forClass(UUID.class);
        verify(scans).start(scanId.capture(), eq(repositoryId));
        verify(scans).fail(scanId.getValue());
        verifyNoInteractions(github, osv);
    }
}
