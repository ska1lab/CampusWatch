package com.campuswatch.module.knowledge.dal;

import com.campuswatch.module.knowledge.dal.dataobject.QaAnswerDO;
import com.campuswatch.module.knowledge.dal.dataobject.QaCitationDO;
import com.campuswatch.module.knowledge.dal.dataobject.QaCitationViewRow;
import com.campuswatch.module.knowledge.dal.dataobject.QaResolutionDO;
import com.campuswatch.module.knowledge.dal.dataobject.QaResolutionViewRow;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface QaAnswerMapper {

    @Insert(
            """
            INSERT INTO qa_answer (
                id, asker_id, parent_answer_id, context_type, context_id, campus_id,
                effective_campus_ids, question, supplement_facts, retrieved_at, status,
                answer_text, claims, missing_facts, conflict_summary, conflict_groups,
                model_name, prompt_version, prompt_tokens, completion_tokens,
                error_code, error_message, created_at
            ) VALUES (
                #{id}, #{askerId}, #{parentAnswerId}, #{contextType}, #{contextId}, #{campusId},
                CAST(#{effectiveCampusIds} AS jsonb), #{question}, CAST(#{supplementFacts} AS jsonb),
                #{retrievedAt}, #{status}, #{answerText}, CAST(#{claims} AS jsonb),
                CAST(#{missingFacts} AS jsonb), #{conflictSummary}, CAST(#{conflictGroups} AS jsonb),
                #{modelName}, #{promptVersion}, #{promptTokens}, #{completionTokens},
                #{errorCode}, #{errorMessage}, #{createdAt}
            )
            """)
    int insertAnswer(QaAnswerDO answer);

    @Select(
            """
            SELECT id, asker_id, parent_answer_id, context_type, context_id, campus_id,
                   effective_campus_ids::text AS effective_campus_ids,
                   question,
                   supplement_facts::text AS supplement_facts,
                   retrieved_at, status, answer_text,
                   claims::text AS claims,
                   missing_facts::text AS missing_facts,
                   conflict_summary,
                   conflict_groups::text AS conflict_groups,
                   model_name, prompt_version, prompt_tokens, completion_tokens,
                   error_code, error_message, created_at
            FROM qa_answer
            WHERE id = #{id}
            """)
    QaAnswerDO selectAnswerById(@Param("id") UUID id);

    @Insert(
            """
            INSERT INTO qa_citation (
                id, answer_id, claim_no, chunk_id, clause_version_id,
                quoted_range, start_offset, end_offset, quoted_text,
                relevance_score, conflict_side, created_at
            ) VALUES (
                #{id}, #{answerId}, #{claimNo}, #{chunkId}, #{clauseVersionId},
                #{quotedRange}, #{startOffset}, #{endOffset}, #{quotedText},
                #{relevanceScore}, #{conflictSide}, #{createdAt}
            )
            ON CONFLICT (answer_id, claim_no, chunk_id) DO NOTHING
            """)
    int insertCitation(QaCitationDO citation);

    @Select(
            """
            SELECT qc.id AS citation_id,
                   qc.claim_no,
                   qc.chunk_id,
                   qc.clause_version_id,
                   cv.clause_id,
                   c.clause_key,
                   v.id AS version_id,
                   v.edition,
                   s.id AS source_id,
                   s.source_code,
                   s.title AS source_title,
                   s.publisher,
                   cv.locator,
                   cv.clause_title,
                   qc.quoted_range,
                   qc.start_offset,
                   qc.end_offset,
                   qc.quoted_text,
                   qc.relevance_score,
                   qc.conflict_side
            FROM qa_citation qc
            INNER JOIN kb_clause_version cv ON cv.id = qc.clause_version_id
            INNER JOIN kb_clause c ON c.id = cv.clause_id
            INNER JOIN kb_version v ON v.id = cv.version_id
            INNER JOIN kb_source s ON s.id = v.source_id
            WHERE qc.answer_id = #{answerId}
            ORDER BY qc.claim_no ASC, qc.id ASC
            """)
    List<QaCitationViewRow> selectCitationsByAnswerId(@Param("answerId") UUID answerId);

    @Insert(
            """
            INSERT INTO qa_resolution (
                id, answer_id, admin_id, reason, cited_clause_version_ids, decided_at
            ) VALUES (
                #{id}, #{answerId}, #{adminId}, #{reason},
                CAST(#{citedClauseVersionIds} AS jsonb), #{decidedAt}
            )
            """)
    int insertResolution(QaResolutionDO resolution);

    @Select(
            """
            SELECT r.id,
                   r.answer_id,
                   r.admin_id,
                   a.display_name AS admin_display_name,
                   r.reason,
                   r.cited_clause_version_ids::text AS cited_clause_version_ids,
                   r.decided_at
            FROM qa_resolution r
            INNER JOIN account a ON a.id = r.admin_id
            WHERE r.answer_id = #{answerId}
            ORDER BY r.decided_at ASC, r.id ASC
            """)
    List<QaResolutionViewRow> selectResolutionsByAnswerId(@Param("answerId") UUID answerId);

    @Select(
            """
            SELECT r.id,
                   r.answer_id,
                   r.admin_id,
                   a.display_name AS admin_display_name,
                   r.reason,
                   r.cited_clause_version_ids::text AS cited_clause_version_ids,
                   r.decided_at
            FROM qa_resolution r
            INNER JOIN account a ON a.id = r.admin_id
            WHERE r.id = #{id}
            """)
    QaResolutionViewRow selectResolutionById(@Param("id") UUID id);
}
