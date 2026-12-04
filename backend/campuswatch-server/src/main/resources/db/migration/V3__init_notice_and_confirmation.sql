-- S02: Manual action drafts, revisions, human confirmations, idempotent command receipts,
-- audit facts, operation attempts, targeted notices, deliveries, and per-recipient read/ack receipts.

CREATE TABLE audit_fact (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    domain VARCHAR(64) NOT NULL,
    source_id UUID NOT NULL,
    source_version BIGINT NOT NULL DEFAULT 1,
    ordinal INT NOT NULL DEFAULT 1,
    kind VARCHAR(64) NOT NULL,
    campus_id UUID NULL REFERENCES campus(id),
    actor_id UUID NOT NULL REFERENCES account(id),
    occurred_at TIMESTAMPTZ NOT NULL,
    from_state VARCHAR(64) NULL,
    to_state VARCHAR(64) NULL,
    incident_id UUID NULL,
    task_id UUID NULL,
    confirmation_id UUID NULL,
    visibility VARCHAR(32) NOT NULL DEFAULT 'ADMIN' CHECK (visibility IN ('ADMIN', 'RECIPIENT', 'REPORTER', 'RESPONDER', 'PUBLIC')),
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    UNIQUE (domain, source_id, source_version, ordinal)
);

CREATE INDEX idx_audit_fact_campus_occurred
    ON audit_fact (campus_id, occurred_at);

CREATE INDEX idx_audit_fact_incident_occurred
    ON audit_fact (incident_id, occurred_at, id);

CREATE TABLE operation_attempt (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    trace_id VARCHAR(64) NOT NULL,
    actor_id UUID NULL REFERENCES account(id),
    campus_id UUID NULL REFERENCES campus(id),
    action VARCHAR(64) NOT NULL,
    target_ref UUID NULL,
    confirmation_id UUID NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    outcome VARCHAR(32) NOT NULL CHECK (outcome IN ('SUCCEEDED', 'REJECTED', 'FAILED')),
    reason_code VARCHAR(64) NULL
);

CREATE INDEX idx_operation_attempt_occurred
    ON operation_attempt (occurred_at DESC, id DESC);

CREATE INDEX idx_operation_attempt_trace
    ON operation_attempt (trace_id);

CREATE TABLE action_draft (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    author_id UUID NOT NULL REFERENCES account(id),
    source_run_id UUID NULL,
    origin VARCHAR(32) NOT NULL CHECK (origin IN ('MANUAL', 'ASSISTANT')),
    action_type VARCHAR(64) NOT NULL CHECK (action_type IN ('PUBLISH_NOTICE')),
    target_ref UUID NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('DRAFT', 'CONFIRMED', 'EXECUTED', 'DISMISSED')),
    current_revision_no INT NOT NULL DEFAULT 1 CHECK (current_revision_no >= 1),
    version BIGINT NOT NULL DEFAULT 1 CHECK (version >= 1),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_action_draft_target_ref
    ON action_draft (target_ref);

CREATE TABLE draft_revision (
    draft_id UUID NOT NULL REFERENCES action_draft(id) ON DELETE CASCADE,
    revision_no INT NOT NULL CHECK (revision_no >= 1),
    payload JSONB NOT NULL,
    editor_id UUID NOT NULL REFERENCES account(id),
    edit_reason VARCHAR(500) NULL,
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (draft_id, revision_no)
);

CREATE TABLE action_confirmation (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    actor_id UUID NOT NULL REFERENCES account(id),
    action_type VARCHAR(64) NOT NULL CHECK (action_type IN ('PUBLISH_NOTICE')),
    target_ref UUID NOT NULL,
    expected_target_version BIGINT NOT NULL DEFAULT 0 CHECK (expected_target_version >= 0),
    draft_id UUID NOT NULL,
    revision_no INT NOT NULL,
    selected_item_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    reviewed_digest CHAR(64) NOT NULL,
    audience_digest CHAR(64) NULL,
    reviewed_snapshot JSONB NOT NULL,
    confirmed_at TIMESTAMPTZ NOT NULL,
    FOREIGN KEY (draft_id, revision_no) REFERENCES draft_revision(draft_id, revision_no)
);

CREATE INDEX idx_action_confirmation_draft
    ON action_confirmation (draft_id, revision_no, confirmed_at DESC);

CREATE INDEX idx_action_confirmation_target
    ON action_confirmation (target_ref);

CREATE TABLE command_receipt (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    actor_id UUID NOT NULL REFERENCES account(id),
    operation VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_digest CHAR(64) NOT NULL,
    confirmation_id UUID NULL REFERENCES action_confirmation(id),
    result_ref UUID NOT NULL,
    response_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    executed_at TIMESTAMPTZ NOT NULL,
    UNIQUE (actor_id, operation, idempotency_key)
);

CREATE UNIQUE INDEX uq_command_receipt_confirmation_id
    ON command_receipt (confirmation_id)
    WHERE confirmation_id IS NOT NULL;

CREATE TABLE notice (
    id UUID PRIMARY KEY,
    kind VARCHAR(32) NOT NULL CHECK (kind IN ('WARNING', 'GENERAL')),
    title VARCHAR(200) NOT NULL,
    issued_by UUID NOT NULL REFERENCES account(id),
    first_published_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 1 CHECK (version >= 1)
);

CREATE INDEX idx_notice_first_published
    ON notice (first_published_at DESC, id DESC);

CREATE TABLE notice_delivery (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    notice_id UUID NOT NULL REFERENCES notice(id),
    seq INT NOT NULL CHECK (seq >= 1),
    kind VARCHAR(32) NOT NULL CHECK (kind IN ('INITIAL', 'CORRECTION', 'RETRACTION')),
    parent_delivery_id UUID NULL REFERENCES notice_delivery(id),
    title VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    audience_rule JSONB NOT NULL,
    needs_ack BOOLEAN NOT NULL DEFAULT TRUE,
    confirmation_id UUID NOT NULL UNIQUE REFERENCES action_confirmation(id),
    published_by UUID NOT NULL REFERENCES account(id),
    published_at TIMESTAMPTZ NOT NULL,
    UNIQUE (notice_id, seq)
);

CREATE UNIQUE INDEX uq_notice_delivery_initial
    ON notice_delivery (notice_id)
    WHERE kind = 'INITIAL';

CREATE INDEX idx_notice_delivery_published_at
    ON notice_delivery (published_at DESC, id DESC);

CREATE TABLE notice_recipient (
    delivery_id UUID NOT NULL REFERENCES notice_delivery(id) ON DELETE CASCADE,
    account_id UUID NOT NULL REFERENCES account(id),
    campus_at_publish UUID NOT NULL REFERENCES campus(id),
    role_at_publish VARCHAR(32) NOT NULL CHECK (role_at_publish IN ('STUDENT_STAFF', 'DUTY_ADMIN', 'RESPONDER')),
    read_at TIMESTAMPTZ NULL,
    acknowledged_at TIMESTAMPTZ NULL,
    PRIMARY KEY (delivery_id, account_id)
);

CREATE INDEX idx_notice_recipient_account_delivery
    ON notice_recipient (account_id, delivery_id);

CREATE INDEX idx_notice_recipient_delivery_campus
    ON notice_recipient (delivery_id, campus_at_publish);
