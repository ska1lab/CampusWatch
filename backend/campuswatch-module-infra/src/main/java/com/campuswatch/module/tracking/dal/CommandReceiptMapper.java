package com.campuswatch.module.tracking.dal;

import com.campuswatch.module.tracking.dal.dataobject.CommandReceiptDO;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CommandReceiptMapper {

    @Insert(
            """
            INSERT INTO command_receipt (
                id, actor_id, operation, idempotency_key, request_digest,
                confirmation_id, result_ref, response_summary, executed_at
            ) VALUES (
                #{id}, #{actorId}, #{operation}, #{idempotencyKey}, #{requestDigest},
                #{confirmationId}, #{resultRef}, CAST(#{responseSummary} AS jsonb), #{executedAt}
            )
            """)
    int insertReceipt(CommandReceiptDO receipt);

    @Select(
            """
            SELECT id, actor_id, operation, idempotency_key, request_digest,
                   confirmation_id, result_ref, response_summary::text AS response_summary, executed_at
            FROM command_receipt
            WHERE actor_id = #{actorId}
              AND operation = #{operation}
              AND idempotency_key = #{idempotencyKey}
            """)
    CommandReceiptDO selectByActorOperationAndKey(
            @Param("actorId") UUID actorId,
            @Param("operation") String operation,
            @Param("idempotencyKey") String idempotencyKey);

    @Select(
            """
            SELECT id, actor_id, operation, idempotency_key, request_digest,
                   confirmation_id, result_ref, response_summary::text AS response_summary, executed_at
            FROM command_receipt
            WHERE confirmation_id = #{confirmationId}
            """)
    CommandReceiptDO selectByConfirmationId(@Param("confirmationId") UUID confirmationId);
}
