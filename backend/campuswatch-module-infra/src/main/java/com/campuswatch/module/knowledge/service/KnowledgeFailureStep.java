package com.campuswatch.module.knowledge.service;

public enum KnowledgeFailureStep {
    FETCH_FILE,
    PARSE_DOCUMENT,
    CHUNK_CLAUSES,
    EMBED_CHUNKS,
    WRITE_VECTOR_STORE
}
