-- S01: Identity, campus scope, admin campus grants, and revocable opaque Bearer sessions.
-- Includes deterministic two-campus, three-role mock fixtures shared across S01-S10 scenarios.

CREATE TABLE campus (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(128) NOT NULL,
    time_zone VARCHAR(64) NOT NULL DEFAULT 'Asia/Shanghai',
    directory_version BIGINT NOT NULL DEFAULT 1 CHECK (directory_version >= 1),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE account (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    login VARCHAR(64) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(32) NOT NULL CHECK (role IN ('STUDENT_STAFF', 'DUTY_ADMIN', 'RESPONDER')),
    home_campus_id UUID NOT NULL REFERENCES campus(id),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_account_campus_role_active
    ON account (home_campus_id, role, active);

CREATE TABLE admin_campus_grant (
    admin_id UUID NOT NULL REFERENCES account(id) ON DELETE CASCADE,
    campus_id UUID NOT NULL REFERENCES campus(id) ON DELETE CASCADE,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (admin_id, campus_id)
);

CREATE INDEX idx_admin_campus_grant_campus
    ON admin_campus_grant (campus_id);

CREATE TABLE auth_session (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    account_id UUID NOT NULL REFERENCES account(id) ON DELETE CASCADE,
    token_digest CHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ NULL
);

CREATE INDEX idx_auth_session_account_active
    ON auth_session (account_id, revoked_at, expires_at);

-- Two-campus mock fixtures (East & West campuses)
INSERT INTO campus (id, code, name, time_zone, directory_version)
VALUES
    ('11111111-1111-4111-8111-000000000001', 'EAST', '东校区', 'Asia/Shanghai', 1),
    ('11111111-1111-4111-8111-000000000002', 'WEST', '西校区', 'Asia/Shanghai', 1);

-- Three-role mock account fixtures (local demo password: campuswatch-demo, PBKDF2-HMAC-SHA256 salted hash)
INSERT INTO account (id, login, display_name, password_hash, role, home_campus_id, active)
VALUES
    (
        '22222222-2222-4222-8222-000000000001',
        'admin.all',
        '张明（双校区值班管理员）',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'DUTY_ADMIN',
        '11111111-1111-4111-8111-000000000001',
        TRUE
    ),
    (
        '22222222-2222-4222-8222-000000000002',
        'admin.east',
        '李华（东校区值班管理员）',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'DUTY_ADMIN',
        '11111111-1111-4111-8111-000000000001',
        TRUE
    ),
    (
        '22222222-2222-4222-8222-000000000003',
        'admin.west',
        '王芳（西校区值班管理员）',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'DUTY_ADMIN',
        '11111111-1111-4111-8111-000000000002',
        TRUE
    ),
    (
        '22222222-2222-4222-8222-000000000004',
        'student.east1',
        '陈晨（东校区学生）',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'STUDENT_STAFF',
        '11111111-1111-4111-8111-000000000001',
        TRUE
    ),
    (
        '22222222-2222-4222-8222-000000000005',
        'student.east2',
        '林晓（东校区教师）',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'STUDENT_STAFF',
        '11111111-1111-4111-8111-000000000001',
        TRUE
    ),
    (
        '22222222-2222-4222-8222-000000000006',
        'student.west1',
        '周宇（西校区学生）',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'STUDENT_STAFF',
        '11111111-1111-4111-8111-000000000002',
        TRUE
    ),
    (
        '22222222-2222-4222-8222-000000000007',
        'responder.east1',
        '赵强（东校区处置员）',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'RESPONDER',
        '11111111-1111-4111-8111-000000000001',
        TRUE
    ),
    (
        '22222222-2222-4222-8222-000000000008',
        'responder.east2',
        '孙伟（东校区处置员）',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'RESPONDER',
        '11111111-1111-4111-8111-000000000001',
        TRUE
    ),
    (
        '22222222-2222-4222-8222-000000000009',
        'responder.west1',
        '吴磊（西校区处置员）',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'RESPONDER',
        '11111111-1111-4111-8111-000000000002',
        TRUE
    ),
    (
        '22222222-2222-4222-8222-000000000010',
        'student.disabled',
        '停用模拟账号',
        '$pbkdf2-sha256$10000$63772d64656d6f2d73616c742d303031$9f4ba72e2f149926a913c4d6b21775ee3b85f1fb79db141f61fadb8e93393547',
        'STUDENT_STAFF',
        '11111111-1111-4111-8111-000000000001',
        FALSE
    );

-- Admin campus grants: admin.all gets both EAST and WEST; admin.east gets EAST; admin.west gets WEST.
INSERT INTO admin_campus_grant (admin_id, campus_id)
VALUES
    ('22222222-2222-4222-8222-000000000001', '11111111-1111-4111-8111-000000000001'),
    ('22222222-2222-4222-8222-000000000001', '11111111-1111-4111-8111-000000000002'),
    ('22222222-2222-4222-8222-000000000002', '11111111-1111-4111-8111-000000000001'),
    ('22222222-2222-4222-8222-000000000003', '11111111-1111-4111-8111-000000000002');
