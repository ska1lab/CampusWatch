package com.campuswatch.module.tracking.dal;

import com.campuswatch.module.tracking.dal.dataobject.AuditFactDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AuditFactMapper {

    @Insert(
            """
            INSERT INTO audit_fact (
                id, domain, source_id, source_version, ordinal, kind,
                campus_id, actor_id, occurred_at, from_state, to_state,
                incident_id, task_id, confirmation_id, visibility, details
            ) VALUES (
                #{id}, #{domain}, #{sourceId}, #{sourceVersion}, #{ordinal}, #{kind},
                #{campusId}, #{actorId}, #{occurredAt}, #{fromState}, #{toState},
                #{incidentId}, #{taskId}, #{confirmationId}, #{visibility}, CAST(#{details} AS jsonb)
            )
            ON CONFLICT (domain, source_id, source_version, ordinal) DO NOTHING
            """)
    int insertIgnoreConflict(AuditFactDO fact);
}
