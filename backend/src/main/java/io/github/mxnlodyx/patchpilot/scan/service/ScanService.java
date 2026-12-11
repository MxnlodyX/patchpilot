package io.github.mxnlodyx.patchpilot.scan.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.github_repo.repository.TrackGitRepoRepository;
import io.github.mxnlodyx.patchpilot.scan.dto.BranchListResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanFinding;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanSummary;
import io.github.mxnlodyx.patchpilot.scan.repository.ScanRepository;

@Service
public class ScanService {
    private static final Logger log = LoggerFactory.getLogger(ScanService.class);
    private final TrackGitRepoRepository repositories;
    private final GitHubScanSource github;
    private final OsvClient osv;
    private final ScanRepository scans;
    private final TaskExecutor executor;

    ScanService(TrackGitRepoRepository repositories, GitHubScanSource github, OsvClient osv,
            ScanRepository scans, @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
        this.repositories = repositories;
        this.github = github;
        this.osv = osv;
        this.scans = scans;
        this.executor = executor;
    }

    public BranchListResponse listBranches(UUID trackedRepositoryId, UUID userId, String accessToken) {
        long githubRepoId = accessibleGithubRepoId(trackedRepositoryId, userId);
        try {
            return github.listBranches(githubRepoId, accessToken);
        } catch (RestClientException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not load GitHub branches", failure);
        }
    }

    public List<ScanSummary> history(UUID userId, int limit, int offset) {
        return scans.history(userId, limit, offset);
    }

    public ScanSummary summary(UUID scanId, UUID userId) {
        return scans.findSummary(scanId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Scan not found"));
    }

    public List<ScanFinding> findings(UUID scanId, UUID userId) {
        return scans.findings(scanId, userId);
    }

    public ScanResponse scan(UUID trackedRepositoryId, UUID userId, String branch, String path, String accessToken) {
        long githubRepoId = accessibleGithubRepoId(trackedRepositoryId, userId);
        UUID scanId = createScan(trackedRepositoryId);
        return runScan(scanId, githubRepoId, branch, path, accessToken);
    }

    public UUID startInBackground(UUID trackedRepositoryId, UUID userId, String branch, String path, String accessToken) {
        long githubRepoId = accessibleGithubRepoId(trackedRepositoryId, userId);
        UUID scanId = createScan(trackedRepositoryId);
        try {
            executor.execute(() -> {
                try {
                    runScan(scanId, githubRepoId, branch, path, accessToken);
                } catch (RuntimeException failure) {
                    log.warn("Background scan {} failed", scanId, failure);
                }
            });
        } catch (RejectedExecutionException failure) {
            scans.fail(scanId);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not start the scan", failure);
        }
        return scanId;
    }

    private UUID createScan(UUID trackedRepositoryId) {
        UUID scanId = UUID.randomUUID();
        if (!scans.start(scanId, trackedRepositoryId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This repository already has an active scan");
        }
        return scanId;
    }

    private ScanResponse runScan(UUID scanId, long githubRepoId, String branch, String path, String accessToken) {
        try {
            var snapshot = github.resolveSnapshot(githubRepoId, branch, accessToken);
            scans.recordCommit(scanId, snapshot.branch(), snapshot.sha());
            List<String> lockfiles = path == null ? github.findLockfiles(snapshot, accessToken) : List.of(path);
            var dependencies = new LinkedHashSet<NpmLockfileParser.Dependency>();
            for (String lockfile : lockfiles) {
                dependencies.addAll(NpmLockfileParser.parse(github.readLockfile(snapshot, lockfile, accessToken)));
            }
            var findings = osv.findNpmAdvisories(List.copyOf(dependencies));

            scans.complete(scanId, findings);
            return new ScanResponse(scanId, "COMPLETED", snapshot.sha(), dependencies.size(), findings.size(),
                    snapshot.branch(), lockfiles);
        } catch (RuntimeException failure) {
            try {
                scans.fail(scanId);
            } catch (RuntimeException updateFailure) {
                failure.addSuppressed(updateFailure);
            }

            if (failure instanceof RestClientException) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GitHub or OSV request failed", failure);
            }
            throw failure;
        }
    }

    private long accessibleGithubRepoId(UUID trackedRepositoryId, UUID userId) {
        return repositories.findByIdAndUser_Id(trackedRepositoryId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tracked repository not found"))
                .getGithubRepoId();
    }
}
