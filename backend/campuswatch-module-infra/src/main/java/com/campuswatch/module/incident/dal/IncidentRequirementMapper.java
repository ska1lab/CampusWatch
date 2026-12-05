package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementDO;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
            WHERE incident_id = #{incidentId}
            ORDER BY created_at ASC, id ASC
            """)
    List<IncidentRequirementDO> selectByIncidentId(@Param("incidentId") UUID incidentId);
}
