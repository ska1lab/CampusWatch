package com.campuswatch.module.tracking.dal;

import com.campuswatch.module.tracking.dal.dataobject.OperationAttemptDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OperationAttemptMapper {

    @Insert(
            """
            INSERT INTO operation_attempt (
                id, trace_id, actor_id, campus_id, action, target_ref,
                confirmation_id, occurred_at, outcome, reason_code
            ) VALUES (
                #{id}, #{traceId}, #{actorId}, #{campusId}, #{action}, #{targetRef},
                #{confirmationId}, #{occurredAt}, #{outcome}, #{reasonCode}
            )
            """)
    int insertAttempt(OperationAttemptDO attempt);
}
