CREATE TABLE patch_pull_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tracked_repository_id UUID NOT NULL REFERENCES tracked_repositories (id),
    target_branch TEXT NOT NULL,
    github_pr_number BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_patch_pr_repository_number UNIQUE (tracked_repository_id, github_pr_number),
    CONSTRAINT chk_patch_pr_target_branch CHECK (btrim(target_branch) <> ''),
    CONSTRAINT chk_patch_pr_number CHECK (github_pr_number > 0),
    CONSTRAINT chk_patch_pr_status CHECK (status IN ('OPEN', 'MERGED', 'CLOSED'))
);

CREATE INDEX idx_patch_pr_repository_branch
    ON patch_pull_requests (tracked_repository_id, target_branch, created_at DESC);

CREATE TABLE patch_findings (
    patch_pr_id UUID NOT NULL REFERENCES patch_pull_requests (id) ON DELETE CASCADE,
    scan_finding_id UUID NOT NULL REFERENCES scan_findings (id),
    target_version TEXT NOT NULL,
    verified_scan_id UUID REFERENCES scans (id),

    PRIMARY KEY (patch_pr_id, scan_finding_id),
    CONSTRAINT chk_patch_finding_target_version CHECK (btrim(target_version) <> '')
);

CREATE INDEX idx_patch_findings_scan_finding
    ON patch_findings (scan_finding_id);

CREATE INDEX idx_patch_findings_verified_scan
    ON patch_findings (verified_scan_id)
    WHERE verified_scan_id IS NOT NULL;
