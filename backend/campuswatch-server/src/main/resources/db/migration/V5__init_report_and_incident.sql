-- S04: Incident reports, supplements, report attachments, incidents, report-incident links,
-- human-confirmed risk decisions, and SET_RISK_LEVEL action type support.

ALTER TABLE action_draft
    DROP CONSTRAINT IF EXISTS action_draft_action_type_check;
ALTER TABLE action_draft
    ADD CONSTRAINT chk_action_draft_action_type
        CHECK (action_type IN ('PUBLISH_NOTICE', 'SET_RISK_LEVEL'));

ALTER TABLE action_confirmation
    DROP CONSTRAINT IF EXISTS action_confirmation_action_type_check;
ALTER TABLE action_confirmation
    ADD CONSTRAINT chk_action_confirmation_action_type
        CHECK (action_type IN ('PUBLISH_NOTICE', 'SET_RISK_LEVEL'));

CREATE TABLE incident_report (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    reporter_id UUID NOT NULL REFERENCES account(id),
    occurred_campus_id UUID NOT NULL REFERENCES campus(id),
    location VARCHAR(200) NOT NULL,
    description TEXT NOT NULL,
    observed_at TIMESTAMPTZ NULL,
    submitted_at TIMESTAMPTZ NOT NULL,
    source_delivery_id UUID NULL REFERENCES notice_delivery(id),
    review_status VARCHAR(32) NOT NULL CHECK (
        review_status IN ('PENDING_REVIEW', 'NEEDS_INFO', 'ACCEPTED', 'DECLINED')
    ),
    review_reason TEXT NULL,
    reviewed_by UUID NULL REFERENCES account(id),
    reviewed_at TIMESTAMPTZ NULL,
    version BIGINT NOT NULL DEFAULT 1 CHECK (version >= 1),
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_incident_report_campus_status_submitted
    ON incident_report (occurred_campus_id, review_status, submitted_at DESC, id DESC);

CREATE INDEX idx_incident_report_reporter_submitted
    ON incident_report (reporter_id, submitted_at DESC, id DESC);

CREATE INDEX idx_incident_report_source_delivery
    ON incident_report (source_delivery_id);

CREATE TABLE report_supplement (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    report_id UUID NOT NULL REFERENCES incident_report(id) ON DELETE CASCADE,
    author_id UUID NOT NULL REFERENCES account(id),
    content TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_report_supplement_report_created
    ON report_supplement (report_id, created_at ASC, id ASC);

CREATE TABLE report_attachment (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    report_id UUID NOT NULL REFERENCES incident_report(id) ON DELETE CASCADE,
    supplement_id UUID NULL REFERENCES report_supplement(id) ON DELETE CASCADE,
    asset_id UUID NOT NULL REFERENCES file_asset(id),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (report_id, asset_id)
);

CREATE INDEX idx_report_attachment_report_created
    ON report_attachment (report_id, created_at ASC, id ASC);

CREATE INDEX idx_report_attachment_asset
    ON report_attachment (asset_id);

CREATE TABLE incident (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    campus_id UUID NOT NULL REFERENCES campus(id),
    phase VARCHAR(32) NOT NULL CHECK (phase IN ('ACCEPTED', 'IN_PROGRESS', 'CLOSED')),
    current_risk VARCHAR(16) NULL CHECK (
        current_risk IS NULL OR current_risk IN ('LOW', 'MEDIUM', 'HIGH')
    ),
    primary_warning_id UUID NULL REFERENCES notice(id),
    accepted_at TIMESTAMPTZ NOT NULL,
    accepted_by UUID NOT NULL REFERENCES account(id),
    intake_report_id UUID NULL REFERENCES incident_report(id),
    first_reported_at TIMESTAMPTZ NULL,
    predecessor_id UUID NULL REFERENCES incident(id),
    relation_kind VARCHAR(32) NULL CHECK (
        relation_kind IS NULL OR relation_kind IN ('FOLLOW_UP', 'RECURRENCE')
    ),
    version BIGINT NOT NULL DEFAULT 1 CHECK (version >= 1),
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_incident_campus_phase_accepted
    ON incident (campus_id, phase, accepted_at DESC, id DESC);

CREATE INDEX idx_incident_primary_warning
    ON incident (primary_warning_id);

CREATE TABLE report_incident_link (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    report_id UUID NOT NULL REFERENCES incident_report(id),
    incident_id UUID NOT NULL REFERENCES incident(id),
    valid_from TIMESTAMPTZ NOT NULL,
    valid_to TIMESTAMPTZ NULL,
    operator_id UUID NOT NULL REFERENCES account(id),
    reason TEXT NULL
);

CREATE UNIQUE INDEX uq_report_incident_link_active
    ON report_incident_link (report_id)
    WHERE valid_to IS NULL;

CREATE INDEX idx_report_incident_link_incident_active
    ON report_incident_link (incident_id, valid_from ASC, id ASC)
    WHERE valid_to IS NULL;

CREATE TABLE risk_decision (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    incident_id UUID NOT NULL REFERENCES incident(id),
    previous_risk VARCHAR(16) NULL CHECK (
        previous_risk IS NULL OR previous_risk IN ('LOW', 'MEDIUM', 'HIGH')
    ),
    new_risk VARCHAR(16) NOT NULL CHECK (new_risk IN ('LOW', 'MEDIUM', 'HIGH')),
    facts TEXT NOT NULL,
    basis_refs JSONB NOT NULL DEFAULT '[]'::jsonb,
    reason TEXT NOT NULL,
    confirmation_id UUID NOT NULL UNIQUE REFERENCES action_confirmation(id),
    decided_by UUID NOT NULL REFERENCES account(id),
    decided_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_risk_decision_incident_decided
    ON risk_decision (incident_id, decided_at ASC, id ASC);
