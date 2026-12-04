-- S03: Controlled file assets, public knowledge sources, versions, campus scopes,
-- logical clauses, clause versions, deterministic chunks, and Flyway-owned pgvector store.

CREATE TABLE file_asset (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    uploader_id UUID NOT NULL REFERENCES account(id),
    purpose VARCHAR(32) NOT NULL CHECK (
        purpose IN ('KNOWLEDGE_SOURCE', 'REPORT_ATTACHMENT', 'FEEDBACK_ATTACHMENT', 'VERIFICATION_EVIDENCE')
    ),
    original_filename VARCHAR(255) NOT NULL,
    storage_ref VARCHAR(512) NOT NULL,
    media_type VARCHAR(128) NOT NULL,
    size BIGINT NOT NULL CHECK (size > 0),
    digest CHAR(64) NOT NULL,
    validation_status VARCHAR(32) NOT NULL CHECK (validation_status IN ('PASSED', 'REJECTED')),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_file_asset_uploader_created
    ON file_asset (uploader_id, created_at DESC);

CREATE INDEX idx_file_asset_purpose_digest
    ON file_asset (purpose, digest);

CREATE TABLE file_asset_content (
    file_id UUID PRIMARY KEY REFERENCES file_asset(id) ON DELETE CASCADE,
    content BYTEA NOT NULL
);

CREATE TABLE kb_source (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    source_code VARCHAR(64) NOT NULL UNIQUE,
    title VARCHAR(200) NOT NULL,
    publisher VARCHAR(128) NOT NULL,
    public_origin VARCHAR(255) NOT NULL,
    summary TEXT NULL,
    created_by UUID NOT NULL REFERENCES account(id),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_kb_source_updated
    ON kb_source (updated_at DESC, id DESC);

CREATE TABLE kb_version (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    source_id UUID NOT NULL REFERENCES kb_source(id),
    edition VARCHAR(64) NOT NULL,
    file_id UUID NOT NULL REFERENCES file_asset(id),
    digest CHAR(64) NOT NULL,
    scope_type VARCHAR(32) NOT NULL CHECK (scope_type IN ('ALL_CAMPUSES', 'SPECIFIC_CAMPUSES')),
    status VARCHAR(32) NOT NULL CHECK (status IN ('DRAFT', 'ACTIVE', 'WITHDRAWN')),
    index_status VARCHAR(32) NOT NULL CHECK (index_status IN ('PENDING', 'PARSING', 'EMBEDDING', 'READY', 'FAILED')),
    failure_step VARCHAR(64) NULL,
    failure_message TEXT NULL,
    index_attempt_count INT NOT NULL DEFAULT 0 CHECK (index_attempt_count >= 0),
    valid_from TIMESTAMPTZ NOT NULL,
    valid_until TIMESTAMPTZ NULL,
    change_summary TEXT NULL,
    supersedes_version_id UUID NULL REFERENCES kb_version(id),
    reviewed_by UUID NULL REFERENCES account(id),
    reviewed_at TIMESTAMPTZ NULL,
    review_reason TEXT NULL,
    version BIGINT NOT NULL DEFAULT 1 CHECK (version >= 1),
    created_by UUID NOT NULL REFERENCES account(id),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    UNIQUE (source_id, edition),
    CHECK (valid_until IS NULL OR valid_until > valid_from)
);

CREATE INDEX idx_kb_version_source_created
    ON kb_version (source_id, created_at DESC, id DESC);

CREATE INDEX idx_kb_version_active_ready
    ON kb_version (status, index_status, valid_from, valid_until);

CREATE INDEX idx_kb_version_file
    ON kb_version (file_id);

CREATE TABLE kb_version_campus (
    version_id UUID NOT NULL REFERENCES kb_version(id) ON DELETE CASCADE,
    campus_id UUID NOT NULL REFERENCES campus(id),
    PRIMARY KEY (version_id, campus_id)
);

CREATE INDEX idx_kb_version_campus_campus
    ON kb_version_campus (campus_id, version_id);

CREATE TABLE kb_clause (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    source_id UUID NOT NULL REFERENCES kb_source(id),
    clause_key VARCHAR(64) NOT NULL,
    material_revision BIGINT NOT NULL DEFAULT 1 CHECK (material_revision >= 1),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    UNIQUE (source_id, clause_key)
);

CREATE TABLE kb_clause_version (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    clause_id UUID NOT NULL REFERENCES kb_clause(id),
    version_id UUID NOT NULL REFERENCES kb_version(id) ON DELETE CASCADE,
    clause_order INT NOT NULL CHECK (clause_order >= 0),
    locator VARCHAR(255) NOT NULL,
    clause_title VARCHAR(200) NOT NULL,
    original_text TEXT NOT NULL,
    valid_from TIMESTAMPTZ NOT NULL,
    valid_until TIMESTAMPTZ NULL,
    withdrawn_at TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (version_id, clause_id),
    UNIQUE (version_id, clause_order)
);

CREATE INDEX idx_kb_clause_version_version_order
    ON kb_clause_version (version_id, clause_order);

CREATE TABLE kb_chunk (
    id UUID PRIMARY KEY,
    clause_version_id UUID NOT NULL REFERENCES kb_clause_version(id) ON DELETE CASCADE,
    ordinal INT NOT NULL CHECK (ordinal >= 0),
    start_offset INT NOT NULL CHECK (start_offset >= 0),
    end_offset INT NOT NULL CHECK (end_offset > start_offset),
    content TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (clause_version_id, ordinal)
);

CREATE INDEX idx_kb_chunk_clause_version
    ON kb_chunk (clause_version_id, ordinal);

-- Flyway takes ownership of Spring AI pgvector table schema (compatible with existing Spring AI schema).
CREATE TABLE IF NOT EXISTS public.vector_store (
    id UUID DEFAULT uuid_generate_v4() PRIMARY KEY,
    content TEXT,
    metadata JSON,
    embedding vector(1536)
);

CREATE INDEX IF NOT EXISTS idx_vector_store_embedding_hnsw
    ON public.vector_store USING hnsw (embedding vector_cosine_ops);
