package io.github.mxnlodyx.patchpilot.scan.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import io.github.mxnlodyx.patchpilot.scan.dto.ScanFinding;
import io.github.mxnlodyx.patchpilot.scan.dto.ScanSummary;

@SpringBootTest(properties = {
    "spring.security.oauth2.client.registration.github.client-id=test-client",
    "spring.security.oauth2.client.registration.github.client-secret=test-secret"
})
@Transactional
class ScanHistoryRepositoryTest {
    @Autowired
    private ScanRepository scans;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void returnsHistoryAndFindingsOnlyForTheRepositoryOwner() {
        UUID owner = insertUser();
        UUID otherUser = insertUser();
        UUID repository = insertTrackedRepository(owner);
        UUID otherRepository = insertTrackedRepository(otherUser);

        UUID olderScan = UUID.randomUUID();
        UUID newerScan = UUID.randomUUID();
        UUID otherScan = UUID.randomUUID();
        assertThat(scans.start(olderScan, repository)).isTrue();
        scans.complete(olderScan, java.util.List.of());
        assertThat(scans.start(newerScan, repository)).isTrue();
        jdbc.update("UPDATE scans SET created_at = CURRENT_TIMESTAMP + INTERVAL '1 second' WHERE id = ?", newerScan);
        scans.recordCommit(newerScan, "feature/dependencies", "a".repeat(40));
        var finding = new ScanFinding("TEST-1", "npm", "example-package", "1.2.3");
        scans.complete(newerScan, java.util.List.of(finding));
        assertThat(scans.start(otherScan, otherRepository)).isTrue();

        assertThat(scans.history(owner, 5, 0)).extracting(ScanSummary::id).containsExactly(newerScan, olderScan);
        assertThat(scans.history(owner, 1, 1)).extracting(ScanSummary::id).containsExactly(olderScan);
        assertThat(scans.findSummary(newerScan, owner)).hasValueSatisfying(summary -> {
            assertThat(summary.branch()).isEqualTo("feature/dependencies");
            assertThat(summary.findingCount()).isEqualTo(1);
            assertThat(summary.createdAt()).isNotNull();
        });
        assertThat(scans.findSummary(newerScan, otherUser)).isEmpty();
        assertThat(scans.findings(newerScan, otherUser)).isEmpty();
        assertThat(scans.findings(newerScan, owner)).containsExactly(finding);
    }

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, github_id, github_username) VALUES (?, ?, ?)",
                id, id.getMostSignificantBits() | Long.MIN_VALUE, "scan-test-" + id);
        return id;
    }

    private UUID insertTrackedRepository(UUID owner) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO tracked_repositories (id, user_id, github_repo_id, full_name) VALUES (?, ?, ?, ?)",
                id, owner, 42L, "test/repository");
        return id;
    }
}
