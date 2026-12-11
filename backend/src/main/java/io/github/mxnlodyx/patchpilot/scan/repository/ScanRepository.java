package io.github.mxnlodyx.patchpilot.scan.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.Upgrade;
import io.github.mxnlodyx.patchpilot.scan.dto.PatchPullRequestResponse;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanFinding;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanSummary;

@Repository
public class ScanRepository {
    private static final String SCAN_SUMMARIES = """
            SELECT s.id, r.full_name, s.branch_name, s.commit_sha, s.status, s.created_at,
                   (SELECT COUNT(*) FROM scan_findings f WHERE f.scan_id = s.id) AS finding_count
            FROM scans s JOIN tracked_repositories r ON r.id = s.tracked_repository_id
            WHERE r.user_id = ?
            """;
    private static final RowMapper<ScanSummary> SUMMARY_MAPPER = (rs, rowNum) -> new ScanSummary(
            rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("branch_name"),
            rs.getString("commit_sha"), rs.getString("status"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getLong("finding_count"));

    private final JdbcTemplate jdbc;

    ScanRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean start(UUID scanId, UUID trackedRepositoryId) {
        return jdbc.update("""
                INSERT INTO scans (id, tracked_repository_id, status, started_at)
                VALUES (?, ?, 'RUNNING', CURRENT_TIMESTAMP)
                ON CONFLICT (tracked_repository_id) WHERE status IN ('QUEUED', 'RUNNING') DO NOTHING
                """, scanId, trackedRepositoryId) == 1;
    }

    public void recordCommit(UUID scanId, String branch, String sha) {
        jdbc.update("UPDATE scans SET branch_name = ?, commit_sha = ? WHERE id = ?", branch, sha, scanId);
    }

    @Transactional
    public void complete(UUID scanId, List<ScanFinding> findings) {
        jdbc.batchUpdate("""
                INSERT INTO scan_findings (scan_id, advisory_id, ecosystem, package_name, installed_version)
                VALUES (?, ?, ?, ?, ?)
                """, findings.stream().map(finding -> new Object[] {
                        scanId, finding.advisoryId(), finding.ecosystem(),
                        finding.packageName(), finding.installedVersion()
                }).toList());
        jdbc.update("UPDATE scans SET status = 'COMPLETED', finished_at = CURRENT_TIMESTAMP WHERE id = ?", scanId);
    }

    public void fail(UUID scanId) {
        jdbc.update("UPDATE scans SET status = 'FAILED', finished_at = CURRENT_TIMESTAMP WHERE id = ?", scanId);
    }

    public List<ScanSummary> history(UUID userId, int limit, int offset) {
        return jdbc.query(SCAN_SUMMARIES + " ORDER BY s.created_at DESC, s.id DESC LIMIT ? OFFSET ?",
                SUMMARY_MAPPER, userId, limit, offset);
    }

    public Optional<ScanSummary> findSummary(UUID scanId, UUID userId) {
        return jdbc.query(SCAN_SUMMARIES + " AND s.id = ?", SUMMARY_MAPPER, userId, scanId).stream().findFirst();
    }

    public Optional<Long> findGithubRepositoryId(UUID scanId, UUID userId) {
        return jdbc.query("""
                SELECT r.github_repo_id
                FROM scans s JOIN tracked_repositories r ON r.id = s.tracked_repository_id
                WHERE s.id = ? AND r.user_id = ?
                """, (rs, rowNum) -> rs.getLong("github_repo_id"), scanId, userId).stream().findFirst();
    }

    public List<ScanFinding> findings(UUID scanId, UUID userId) {
        return jdbc.query("""
                SELECT f.advisory_id, f.ecosystem, f.package_name, f.installed_version
                FROM scan_findings f
                JOIN scans s ON s.id = f.scan_id
                JOIN tracked_repositories r ON r.id = s.tracked_repository_id
                WHERE f.scan_id = ? AND r.user_id = ?
                ORDER BY f.package_name, f.installed_version, f.advisory_id
                """, (rs, rowNum) -> new ScanFinding(
                rs.getString("advisory_id"), rs.getString("ecosystem"),
                rs.getString("package_name"), rs.getString("installed_version")), scanId, userId);
    }

    @Transactional
    public void recordPatchPullRequest(UUID scanId, UUID userId, String branch, PatchPullRequestResponse pull,
            List<Upgrade> upgrades) {
        UUID patchId = jdbc.queryForObject("""
                INSERT INTO patch_pull_requests (tracked_repository_id, target_branch, github_pr_number, status)
                SELECT r.id, ?, ?, ? FROM scans s JOIN tracked_repositories r ON r.id = s.tracked_repository_id
                WHERE s.id = ? AND r.user_id = ?
                ON CONFLICT (tracked_repository_id, github_pr_number)
                DO UPDATE SET status = EXCLUDED.status RETURNING id
                """, UUID.class, branch, pull.number(), pull.status(), scanId, userId);
        jdbc.batchUpdate("""
                INSERT INTO patch_findings (patch_pr_id, scan_finding_id, target_version)
                SELECT ?, id, ? FROM scan_findings
                WHERE scan_id = ? AND ecosystem = 'npm' AND package_name = ? AND installed_version = ?
                ON CONFLICT (patch_pr_id, scan_finding_id) DO NOTHING
                """, upgrades.stream().map(upgrade -> new Object[] {
                        patchId, upgrade.targetVersion(), scanId, upgrade.packageName(), upgrade.installedVersion()
                }).toList());
    }
}
