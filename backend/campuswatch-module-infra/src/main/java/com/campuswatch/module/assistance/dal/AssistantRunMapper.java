package com.campuswatch.module.assistance.dal;

import com.campuswatch.module.assistance.dal.dataobject.AssistantRunDO;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * Registered via {@code @MapperScan("com.campuswatch.module.**.dal")} without {@code @Mapper}
 * to satisfy ArchUnit's assistance-package boundary guard.
 */
public interface AssistantRunMapper {

    @Insert(
            """
            INSERT INTO assistant_run (
                id, actor_id, parent_run_id, context_type, context_id, campus_id,
                mode, status, prompt_text, supplement_facts, summary_text,
                missing_facts, verified_materials, generated_draft_ids,
                model_name, prompt_version, prompt_tokens, completion_tokens,
                failure_step, error_code, error_message, created_at, completed_at
            ) VALUES (
                #{id}, #{actorId}, #{parentRunId}, #{contextType}, #{contextId}, #{campusId},
                #{mode}, #{status}, #{promptText}, CAST(#{supplementFacts} AS jsonb), #{summaryText},
                CAST(#{missingFacts} AS jsonb), CAST(#{verifiedMaterials} AS jsonb), CAST(#{generatedDraftIds} AS jsonb),
                #{modelName}, #{promptVersion}, #{promptTokens}, #{completionTokens},
                #{failureStep}, #{errorCode}, #{errorMessage}, #{createdAt}, #{completedAt}
            )
            """)
    int insertRun(AssistantRunDO run);

    @Select(
            """
            SELECT id, actor_id, parent_run_id, context_type, context_id, campus_id,
                   mode, status, prompt_text, supplement_facts::text AS supplement_facts,
                   summary_text, missing_facts::text AS missing_facts,
                   verified_materials::text AS verified_materials,
                   generated_draft_ids::text AS generated_draft_ids,
                   model_name, prompt_version, prompt_tokens, completion_tokens,
                   failure_step, error_code, error_message, created_at, completed_at
            FROM assistant_run
            WHERE id = #{id}
            """)
    AssistantRunDO selectById(@Param("id") UUID id);

    @Update(
            """
            UPDATE assistant_run
            SET generated_draft_ids = CAST(#{generatedDraftIds} AS jsonb)
            WHERE id = #{id}
            """)
    int updateGeneratedDraftIds(
            @Param("id") UUID id, @Param("generatedDraftIds") String generatedDraftIds);
}
