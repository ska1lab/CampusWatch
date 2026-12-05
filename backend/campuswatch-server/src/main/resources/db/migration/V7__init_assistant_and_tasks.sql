-- S06: Agent assistant runs & tool calls, draft citations with material-revision tracking,
-- draft dismissal audit fields, DISPATCH_TASKS action type support, incident requirements,
-- and formal collaborative incident tasks.

ALTER TABLE action_draft
    DROP CONSTRAINT IF EXISTS chk_action_draft_action_type;
ALTER TABLE action_draft
    ADD CONSTRAINT chk_action_draft_action_type
        CHECK (action_type IN ('PUBLISH_NOTICE', 'SET_RISK_LEVEL', 'DISPATCH_TASKS'));

ALTER TABLE action_draft
    ADD COLUMN dismissed_by UUID NULL REFERENCES account(id),
    ADD COLUMN dismissed_at TIMESTAMPTZ NULL,
    ADD COLUMN dismiss_reason VARCHAR(500) NULL;

ALTER TABLE action_confirmation
    DROP CONSTRAINT IF EXISTS chk_action_confirmation_action_type;
ALTER TABLE action_confirmation
    ADD CONSTRAINT chk_action_confirmation_action_type
        CHECK (action_type IN ('PUBLISH_NOTICE', 'SET_RISK_LEVEL', 'DISPATCH_TASKS'));

CREATE INDEX idx_action_draft_updated
    ON action_draft (updated_at DESC, id DESC);

CREATE TABLE assistant_run (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    actor_id UUID NOT NULL REFERENCES account(id),
    parent_run_id UUID NULL REFERENCES assistant_run(id),
    context_type VARCHAR(32) NOT NULL CHECK (context_type IN ('INCIDENT', 'REPORT')),
    context_id UUID NOT NULL,
    campus_id UUID NOT NULL REFERENCES campus(id),
    mode VARCHAR(32) NOT NULL CHECK (
        mode IN ('INCIDENT_TRIAGE', 'DRAFT_NOTICE', 'DRAFT_TASKS', 'REPORT_FOLLOW_UP')
    ),
    status VARCHAR(32) NOT NULL CHECK (
        status IN ('COMPLETED', 'NEEDS_CLARIFICATION', 'FAILED')
    ),
    prompt_text TEXT NOT NULL DEFAULT '',
    supplement_facts JSONB NOT NULL DEFAULT '{}'::jsonb,
    summary_text TEXT NOT NULL DEFAULT '',
    missing_facts JSONB NOT NULL DEFAULT '[]'::jsonb,
    verified_materials JSONB NOT NULL DEFAULT '[]'::jsonb,
    generated_draft_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    model_name VARCHAR(128) NOT NULL,
    prompt_version VARCHAR(64) NOT NULL,
    prompt_tokens INT NOT NULL DEFAULT 0 CHECK (prompt_tokens >= 0),
    completion_tokens INT NOT NULL DEFAULT 0 CHECK (completion_tokens >= 0),
    failure_step VARCHAR(64) NULL,
    error_code VARCHAR(64) NULL,
    error_message TEXT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_assistant_run_actor_created
    ON assistant_run (actor_id, created_at DESC, id DESC);

CREATE INDEX idx_assistant_run_context_created
    ON assistant_run (context_type, context_id, created_at DESC, id DESC);

CREATE INDEX idx_assistant_run_campus_created
    ON assistant_run (campus_id, created_at DESC, id DESC);

ALTER TABLE action_draft
    ADD CONSTRAINT fk_action_draft_source_run
        FOREIGN KEY (source_run_id) REFERENCES assistant_run(id);

CREATE TABLE assistant_tool_call (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    run_id UUID NOT NULL REFERENCES assistant_run(id) ON DELETE CASCADE,
    sequence INT NOT NULL CHECK (sequence >= 1),
    tool_name VARCHAR(64) NOT NULL,
    sanitized_args JSONB NOT NULL DEFAULT '{}'::jsonb,
    outcome VARCHAR(32) NOT NULL CHECK (outcome IN ('SUCCEEDED', 'FAILED')),
    result_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_code VARCHAR(64) NULL,
    error_message TEXT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    UNIQUE (run_id, sequence)
);

CREATE INDEX idx_assistant_tool_call_run_seq
    ON assistant_tool_call (run_id, sequence ASC);

CREATE TABLE draft_citation (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    draft_id UUID NOT NULL,
    revision_no INT NOT NULL,
    clause_version_id UUID NOT NULL REFERENCES kb_clause_version(id),
    clause_id UUID NOT NULL REFERENCES kb_clause(id),
    material_revision BIGINT NOT NULL CHECK (material_revision >= 1),
    is_critical BOOLEAN NOT NULL DEFAULT TRUE,
    supported_statement VARCHAR(500) NOT NULL,
    locator VARCHAR(255) NOT NULL,
    edition VARCHAR(64) NOT NULL,
    source_title VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    FOREIGN KEY (draft_id, revision_no) REFERENCES draft_revision(draft_id, revision_no) ON DELETE CASCADE,
    UNIQUE (draft_id, revision_no, clause_version_id)
);

CREATE INDEX idx_draft_citation_draft_rev
    ON draft_citation (draft_id, revision_no, created_at ASC, id ASC);

CREATE INDEX idx_draft_citation_clause_version
    ON draft_citation (clause_version_id);

CREATE TABLE incident_requirement (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    incident_id UUID NOT NULL REFERENCES incident(id),
    description VARCHAR(500) NOT NULL,
    required BOOLEAN NOT NULL DEFAULT TRUE,
    waived_at TIMESTAMPTZ NULL,
    waiver_reason TEXT NULL,
    waived_by UUID NULL REFERENCES account(id),
    waiver_confirmation_id UUID NULL REFERENCES action_confirmation(id),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (incident_id, id),
    CHECK (
        (waived_at IS NULL AND waiver_reason IS NULL AND waived_by IS NULL AND waiver_confirmation_id IS NULL)
        OR (waived_at IS NOT NULL AND waiver_reason IS NOT NULL AND waived_by IS NOT NULL AND waiver_confirmation_id IS NOT NULL)
    )
);

CREATE INDEX idx_incident_requirement_incident
    ON incident_requirement (incident_id, created_at ASC, id ASC);

CREATE TABLE incident_task (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    incident_id UUID NOT NULL REFERENCES incident(id),
    requirement_id UUID NOT NULL,
    title VARCHAR(200) NOT NULL,
    current_assignee_id UUID NOT NULL REFERENCES account(id),
    status VARCHAR(32) NOT NULL CHECK (
        status IN ('ASSIGNED', 'IN_PROGRESS', 'SUBMITTED', 'ACCEPTED', 'CANCELLED')
    ),
    acceptance_criteria TEXT NOT NULL,
    dispatched_at TIMESTAMPTZ NOT NULL,
    dispatched_by UUID NOT NULL REFERENCES account(id),
    version BIGINT NOT NULL DEFAULT 1 CHECK (version >= 1),
    source_draft_item_id VARCHAR(128) NOT NULL UNIQUE,
    dispatch_confirmation_id UUID NOT NULL REFERENCES action_confirmation(id),
    cancel_confirmation_id UUID NULL REFERENCES action_confirmation(id),
    replaces_task_id UUID NULL REFERENCES incident_task(id),
    updated_at TIMESTAMPTZ NOT NULL,
    FOREIGN KEY (incident_id, requirement_id) REFERENCES incident_requirement(incident_id, id)
);

CREATE UNIQUE INDEX uq_incident_task_active_requirement
    ON incident_task (requirement_id)
    WHERE status <> 'CANCELLED';

CREATE INDEX idx_incident_task_incident_dispatched
    ON incident_task (incident_id, dispatched_at DESC, id DESC);

CREATE INDEX idx_incident_task_assignee_status_dispatched
    ON incident_task (current_assignee_id, status, dispatched_at DESC, id DESC);
