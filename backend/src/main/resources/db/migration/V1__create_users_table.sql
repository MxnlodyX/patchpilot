CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    github_id BIGINT NOT NULL UNIQUE,
    github_username VARCHAR(255) NOT NULL,

    email VARCHAR(255),
    full_name VARCHAR(255),
    avatar_url TEXT,

    role VARCHAR(20) NOT NULL DEFAULT 'USER',
    is_active BOOLEAN NOT NULL DEFAULT TRUE,

    last_login_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_users_role
        CHECK (role IN ('ADMIN', 'USER'))
);