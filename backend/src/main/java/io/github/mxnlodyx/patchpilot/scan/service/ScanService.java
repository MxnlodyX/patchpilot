package io.github.mxnlodyx.patchpilot.scan.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.github_repo.repository.TrackGitRepoRepository;
import io.github.mxnlodyx.patchpilot.scan.dto.BranchListResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchSuggestionResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanFinding;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanSummary;
import io.github.mxnlodyx.patchpilot.scan.repository.ScanRepository;

@Service
public class ScanService {
    private final TrackGitRepoRepository repositories;
    private final GitHubScanSource github;
    private final OsvClient osv;
    private final ScanRepository scans;

    ScanService(TrackGitRepoRepository repositories, GitHubScanSource github, OsvClient osv,
            ScanRepository scans) {
        this.repositories = repositories;
        this.github = github;
        this.osv = osv;
        this.scans = scans;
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
        UUID scanId = UUID.randomUUID();
        if (!scans.start(scanId, trackedRepositoryId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This repository already has an active scan");
        }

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
