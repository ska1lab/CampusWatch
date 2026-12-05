package com.campuswatch.module.assistance.dal;

import com.campuswatch.module.assistance.dal.dataobject.AssistantToolCallDO;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * Registered via {@code @MapperScan("com.campuswatch.module.**.dal")} without {@code @Mapper}
 * to satisfy ArchUnit's assistance-package boundary guard.
 */
public interface AssistantToolCallMapper {

    @Insert(
            """
            INSERT INTO assistant_tool_call (
                id, run_id, sequence, tool_name, sanitized_args, outcome,
                result_summary, error_code, error_message, occurred_at
            ) VALUES (
                #{id}, #{runId}, #{sequence}, #{toolName}, CAST(#{sanitizedArgs} AS jsonb),
                #{outcome}, CAST(#{resultSummary} AS jsonb), #{errorCode}, #{errorMessage}, #{occurredAt}
            )
            """)
    int insertToolCall(AssistantToolCallDO toolCall);

    @Select(
            """
            SELECT id, run_id, sequence, tool_name, sanitized_args::text AS sanitized_args,
                   outcome, result_summary::text AS result_summary,
                   error_code, error_message, occurred_at
            FROM assistant_tool_call
            WHERE run_id = #{runId}
            ORDER BY sequence ASC
            """)
    List<AssistantToolCallDO> selectByRunId(@Param("runId") UUID runId);
}
