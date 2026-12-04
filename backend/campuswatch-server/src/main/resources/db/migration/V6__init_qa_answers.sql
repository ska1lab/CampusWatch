-- S05: Grounded QA answers, item-level clause citations, and admin conflict resolutions.

CREATE TABLE qa_answer (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    asker_id UUID NOT NULL REFERENCES account(id),
    parent_answer_id UUID NULL REFERENCES qa_answer(id),
    context_type VARCHAR(32) NOT NULL CHECK (context_type IN ('GENERAL', 'INCIDENT', 'REPORT')),
    context_id UUID NULL,
    campus_id UUID NULL REFERENCES campus(id),
    effective_campus_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    question TEXT NOT NULL,
    supplement_facts JSONB NOT NULL DEFAULT '{}'::jsonb,
    retrieved_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (
        status IN ('ANSWERED', 'NEEDS_CLARIFICATION', 'INSUFFICIENT_EVIDENCE', 'CONFLICT', 'FAILED')
    ),
    answer_text TEXT NOT NULL DEFAULT '',
    claims JSONB NOT NULL DEFAULT '[]'::jsonb,
    missing_facts JSONB NOT NULL DEFAULT '[]'::jsonb,
    conflict_summary TEXT NULL,
    conflict_groups JSONB NOT NULL DEFAULT '[]'::jsonb,
    model_name VARCHAR(128) NOT NULL,
    prompt_version VARCHAR(64) NOT NULL,
    prompt_tokens INT NOT NULL DEFAULT 0 CHECK (prompt_tokens >= 0),
    completion_tokens INT NOT NULL DEFAULT 0 CHECK (completion_tokens >= 0),
    error_code VARCHAR(64) NULL,
    error_message TEXT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CHECK (
        (context_type = 'GENERAL' AND context_id IS NULL)
        OR (context_type IN ('INCIDENT', 'REPORT') AND context_id IS NOT NULL)
    )
);

CREATE INDEX idx_qa_answer_asker_created
    ON qa_answer (asker_id, created_at DESC, id DESC);

CREATE INDEX idx_qa_answer_context_created
    ON qa_answer (context_type, context_id, created_at DESC, id DESC);

CREATE INDEX idx_qa_answer_campus_status
    ON qa_answer (campus_id, status, created_at DESC);

CREATE TABLE qa_citation (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    answer_id UUID NOT NULL REFERENCES qa_answer(id) ON DELETE CASCADE,
    claim_no INT NOT NULL CHECK (claim_no >= 1),
    chunk_id UUID NOT NULL REFERENCES kb_chunk(id),
    clause_version_id UUID NOT NULL REFERENCES kb_clause_version(id),
    quoted_range VARCHAR(64) NOT NULL,
    start_offset INT NOT NULL CHECK (start_offset >= 0),
    end_offset INT NOT NULL CHECK (end_offset > start_offset),
    quoted_text TEXT NOT NULL,
    relevance_score DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    conflict_side VARCHAR(32) NULL,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (answer_id, claim_no, chunk_id)
);

CREATE INDEX idx_qa_citation_answer_claim
    ON qa_citation (answer_id, claim_no ASC, id ASC);

CREATE INDEX idx_qa_citation_clause_version
    ON qa_citation (clause_version_id);

CREATE TABLE qa_resolution (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    answer_id UUID NOT NULL REFERENCES qa_answer(id) ON DELETE CASCADE,
    admin_id UUID NOT NULL REFERENCES account(id),
    reason TEXT NOT NULL,
    cited_clause_version_ids JSONB NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_qa_resolution_answer_decided
    ON qa_resolution (answer_id, decided_at ASC, id ASC);

CREATE INDEX idx_qa_resolution_admin_decided
    ON qa_resolution (admin_id, decided_at DESC);
