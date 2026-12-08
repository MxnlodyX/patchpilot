package io.github.mxnlodyx.patchpilot.github_repo.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import io.github.mxnlodyx.patchpilot.github_repo.entity.TrackGitRepo;
import io.github.mxnlodyx.patchpilot.github_repo.repository.TrackGitRepoRepository;

@Service
public class TrackGitRepoService {

    private final TrackGitRepoRepository trackGitRepoRepository;

    public TrackGitRepoService(TrackGitRepoRepository trackGitRepoRepository) {
        this.trackGitRepoRepository = trackGitRepoRepository;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TrackGitRepo track(UUID userId, Long githubRepoId, String fullName) {
        trackGitRepoRepository.insertIfAbsent(userId, githubRepoId, fullName);
        return trackGitRepoRepository.findByUser_IdAndGithubRepoId(userId, githubRepoId)
                .orElseThrow(() -> new IllegalStateException("Tracked repository is missing after insert"));
    }
}
