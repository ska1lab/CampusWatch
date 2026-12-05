-- S07: Task feedback, feedback attachments, task reviews, reassignment/replacement tracking,
-- CANCEL_TASK / CANCEL_AND_WAIVE / CLOSE_INCIDENT confirmation action types,
-- incident closures, and closure verification attachments.

ALTER TABLE action_draft
    DROP CONSTRAINT IF EXISTS chk_action_draft_action_type;
ALTER TABLE action_draft
    ADD CONSTRAINT chk_action_draft_action_type
        CHECK (action_type IN (
            'PUBLISH_NOTICE',
            'SET_RISK_LEVEL',
            'DISPATCH_TASKS',
            'CANCEL_TASK',
            'CANCEL_AND_WAIVE',
            'CLOSE_INCIDENT'
        ));

ALTER TABLE action_confirmation
    DROP CONSTRAINT IF EXISTS chk_action_confirmation_action_type;
ALTER TABLE action_confirmation
    ADD CONSTRAINT chk_action_confirmation_action_type
        CHECK (action_type IN (
            'PUBLISH_NOTICE',
            'SET_RISK_LEVEL',
            'DISPATCH_TASKS',
            'CANCEL_TASK',
            'CANCEL_AND_WAIVE',
            'CLOSE_INCIDENT'
        ));

ALTER TABLE incident_task
    ADD COLUMN assignment_version BIGINT NOT NULL DEFAULT 1 CHECK (assignment_version >= 1),
    ADD COLUMN last_reassigned_confirmation_id UUID NULL REFERENCES action_confirmation(id);

CREATE INDEX idx_incident_task_last_reassigned_confirmation
    ON incident_task (last_reassigned_confirmation_id)
    WHERE last_reassigned_confirmation_id IS NOT NULL;

CREATE TABLE task_feedback (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    task_id UUID NOT NULL REFERENCES incident_task(id),
    author_id UUID NOT NULL REFERENCES account(id),
    kind VARCHAR(32) NOT NULL CHECK (kind IN ('PROGRESS', 'FINAL_RESULT')),
    submitted_at TIMESTAMPTZ NOT NULL,
    content TEXT NOT NULL,
    assignment_version BIGINT NOT NULL CHECK (assignment_version >= 1),
    task_version BIGINT NOT NULL CHECK (task_version >= 1),
    UNIQUE (task_id, id)
);

CREATE INDEX idx_task_feedback_task_submitted
    ON task_feedback (task_id, submitted_at ASC, id ASC);

CREATE TABLE feedback_attachment (
    feedback_id UUID NOT NULL REFERENCES task_feedback(id) ON DELETE CASCADE,
    asset_id UUID NOT NULL REFERENCES file_asset(id),
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (feedback_id, asset_id)
);

CREATE INDEX idx_feedback_attachment_asset
    ON feedback_attachment (asset_id);

CREATE TABLE task_review (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    task_id UUID NOT NULL,
    feedback_id UUID NOT NULL UNIQUE,
    admin_id UUID NOT NULL REFERENCES account(id),
    result VARCHAR(32) NOT NULL CHECK (result IN ('ACCEPT', 'REJECT')),
    reason TEXT NULL,
    reviewed_at TIMESTAMPTZ NOT NULL,
    FOREIGN KEY (task_id, feedback_id) REFERENCES task_feedback(task_id, id)
);

CREATE INDEX idx_task_review_task_reviewed
    ON task_review (task_id, reviewed_at ASC, id ASC);

CREATE TABLE incident_closure (
    incident_id UUID PRIMARY KEY REFERENCES incident(id),
    mode VARCHAR(32) NOT NULL CHECK (mode IN ('NORMAL', 'ZERO_TASK')),
    verified_evidence_refs JSONB NOT NULL DEFAULT '[]'::jsonb,
    conclusion TEXT NOT NULL,
    no_task_reason TEXT NULL,
    confirmation_id UUID NOT NULL UNIQUE REFERENCES action_confirmation(id),
    closed_by UUID NOT NULL REFERENCES account(id),
    closed_at TIMESTAMPTZ NOT NULL,
    fact_cutoff TIMESTAMPTZ NOT NULL,
    CHECK (
        (mode = 'ZERO_TASK' AND no_task_reason IS NOT NULL AND length(btrim(no_task_reason)) > 0)
        OR (mode = 'NORMAL')
    )
);

CREATE TABLE closure_attachment (
    incident_id UUID NOT NULL REFERENCES incident_closure(incident_id) ON DELETE CASCADE,
    asset_id UUID NOT NULL REFERENCES file_asset(id),
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (incident_id, asset_id)
);

CREATE INDEX idx_closure_attachment_asset
    ON closure_attachment (asset_id);
