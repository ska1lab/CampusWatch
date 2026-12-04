package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.RiskDecisionDO;
import com.campuswatch.module.incident.dal.dataobject.RiskDecisionRow;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RiskDecisionMapper {

    @Insert(
            """
            INSERT INTO risk_decision (
                id, incident_id, previous_risk, new_risk, facts,
                basis_refs, reason, confirmation_id, decided_by, decided_at
            ) VALUES (
                #{id}, #{incidentId}, #{previousRisk}, #{newRisk}, #{facts},
                CAST(#{basisRefs} AS jsonb), #{reason}, #{confirmationId}, #{decidedBy}, #{decidedAt}
            )
            """)
    int insertDecision(RiskDecisionDO decision);

    @Select(
            """
            SELECT rd.id AS decision_id,
                   rd.incident_id,
                   rd.previous_risk,
                   rd.new_risk,
                   rd.facts,
                   rd.basis_refs::text AS basis_refs,
                   rd.reason,
                   rd.confirmation_id,
                   rd.decided_by,
                   acc.display_name AS decided_by_name,
                   rd.decided_at
            FROM risk_decision rd
            INNER JOIN account acc ON acc.id = rd.decided_by
            WHERE rd.incident_id = #{incidentId}
            ORDER BY rd.decided_at ASC, rd.id ASC
            """)
    List<RiskDecisionRow> selectByIncidentId(@Param("incidentId") UUID incidentId);

    @Select(
            """
            SELECT rd.id AS decision_id,
                   rd.incident_id,
                   rd.previous_risk,
                   rd.new_risk,
                   rd.facts,
                   rd.basis_refs::text AS basis_refs,
                   rd.reason,
                   rd.confirmation_id,
                   rd.decided_by,
                   acc.display_name AS decided_by_name,
                   rd.decided_at
            FROM risk_decision rd
            INNER JOIN account acc ON acc.id = rd.decided_by
            WHERE rd.id = #{decisionId}
            """)
    RiskDecisionRow selectRowById(@Param("decisionId") UUID decisionId);
}
