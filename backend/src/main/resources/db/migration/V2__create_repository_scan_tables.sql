CREATE TABLE tracked_repositories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users (id),
    github_repo_id BIGINT NOT NULL,
    full_name TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_tracked_repositories_user_repo UNIQUE (user_id, github_repo_id)
);

CREATE TABLE scans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tracked_repository_id UUID NOT NULL REFERENCES tracked_repositories (id),
    status VARCHAR(20) NOT NULL DEFAULT 'QUEUED',
    commit_sha VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,

    CONSTRAINT chk_scans_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX idx_scans_repository_created
    ON scans (tracked_repository_id, created_at DESC);

CREATE UNIQUE INDEX uq_scans_one_active_per_repo
    ON scans (tracked_repository_id)
    WHERE status IN ('QUEUED', 'RUNNING');

CREATE TABLE scan_findings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scan_id UUID NOT NULL REFERENCES scans (id),
    advisory_id TEXT NOT NULL,
    ecosystem TEXT NOT NULL,
    package_name TEXT NOT NULL,
    installed_version TEXT NOT NULL,
    fixed_version TEXT,
    severity VARCHAR(20) NOT NULL DEFAULT 'UNKNOWN',

    CONSTRAINT chk_scan_findings_severity
        CHECK (severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'UNKNOWN'))
);

CREATE INDEX idx_scan_findings_scan
    ON scan_findings (scan_id);
