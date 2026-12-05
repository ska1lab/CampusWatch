package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementRow;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface IncidentRequirementMapper {

    @Insert(
            """
            INSERT INTO incident_requirement (
                id, incident_id, description, required,
                waived_at, waiver_reason, waived_by, waiver_confirmation_id, created_at
            ) VALUES (
                #{id}, #{incidentId}, #{description}, #{required},
                #{waivedAt}, #{waiverReason}, #{waivedBy}, #{waiverConfirmationId}, #{createdAt}
            )
            """)
    int insertRequirement(IncidentRequirementDO requirement);

    @Select(
            """
            SELECT id, incident_id, description, required,
                   waived_at, waiver_reason, waived_by, waiver_confirmation_id, created_at
            FROM incident_requirement
            WHERE id = #{id}
            """)
    IncidentRequirementDO selectById(@Param("id") UUID id);

    @Select(
            """
            SELECT id, incident_id, description, required,
                   waived_at, waiver_reason, waived_by, waiver_confirmation_id, created_at
            FROM incident_requirement
            WHERE id = #{id}
            FOR UPDATE
            """)
    IncidentRequirementDO selectByIdForUpdate(@Param("id") UUID id);

    @Select(
            """
            SELECT id, incident_id, description, required,
                   waived_at, waiver_reason, waived_by, waiver_confirmation_id, created_at
            FROM incident_requirement
            WHERE incident_id = #{incidentId}
            ORDER BY created_at ASC, id ASC
            """)
    List<IncidentRequirementDO> selectByIncidentId(@Param("incidentId") UUID incidentId);

    @Select(
            """
            SELECT r.id AS requirement_id,
                   r.incident_id,
                   r.description,
                   r.required,
                   r.waived_at,
                   r.waiver_reason,
                   r.waived_by,
                   acc.display_name AS waived_by_name,
                   r.waiver_confirmation_id,
                   r.created_at
            FROM incident_requirement r
            LEFT JOIN account acc ON acc.id = r.waived_by
            WHERE r.id = #{requirementId}
            """)
    IncidentRequirementRow selectRowById(@Param("requirementId") UUID requirementId);

    @Select(
            """
            SELECT r.id AS requirement_id,
                   r.incident_id,
                   r.description,
                   r.required,
                   r.waived_at,
                   r.waiver_reason,
                   r.waived_by,
                   acc.display_name AS waived_by_name,
                   r.waiver_confirmation_id,
                   r.created_at
            FROM incident_requirement r
            LEFT JOIN account acc ON acc.id = r.waived_by
            WHERE r.incident_id = #{incidentId}
            ORDER BY r.created_at ASC, r.id ASC
            """)
    List<IncidentRequirementRow> selectRowsByIncidentId(@Param("incidentId") UUID incidentId);

    @Update(
            """
            UPDATE incident_requirement
            SET waived_at = #{waivedAt},
                waiver_reason = #{waiverReason},
                waived_by = #{waivedBy},
                waiver_confirmation_id = #{waiverConfirmationId}
            WHERE id = #{id}
              AND required = TRUE
              AND waived_at IS NULL
            """)
    int markWaived(
            @Param("id") UUID id,
            @Param("waivedAt") Instant waivedAt,
            @Param("waiverReason") String waiverReason,
            @Param("waivedBy") UUID waivedBy,
            @Param("waiverConfirmationId") UUID waiverConfirmationId);
}
