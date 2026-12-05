package com.campuswatch.module.tracking.dal;

import com.campuswatch.module.tracking.dal.dataobject.AuditFactDO;
import com.campuswatch.module.tracking.dal.dataobject.AuditFactTimelineRow;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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

    @Select(
            """
            SELECT af.id AS fact_id,
                   af.domain,
                   af.kind,
                   af.source_id,
                   af.source_version,
                   af.ordinal,
                   af.actor_id,
                   acc.login AS actor_login,
                   acc.display_name AS actor_name,
                   af.occurred_at,
                   af.from_state,
                   af.to_state,
                   af.incident_id,
                   af.task_id,
                   af.confirmation_id,
                   af.visibility,
                   af.details::text AS details
            FROM audit_fact af
            INNER JOIN account acc ON acc.id = af.actor_id
            WHERE af.incident_id = #{incidentId}
            ORDER BY af.occurred_at ASC, af.id ASC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<AuditFactTimelineRow> selectIncidentTimelinePage(
            @Param("incidentId") UUID incidentId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM audit_fact WHERE incident_id = #{incidentId}")
    long countIncidentTimeline(@Param("incidentId") UUID incidentId);
}
