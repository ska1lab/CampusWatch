package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentSummaryRow;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface IncidentMapper {

    @Insert(
            """
            INSERT INTO incident (
                id, campus_id, phase, current_risk, primary_warning_id,
                accepted_at, accepted_by, intake_report_id, first_reported_at,
                predecessor_id, relation_kind, version, updated_at
            ) VALUES (
                #{id}, #{campusId}, #{phase}, #{currentRisk}, #{primaryWarningId},
                #{acceptedAt}, #{acceptedBy}, #{intakeReportId}, #{firstReportedAt},
                #{predecessorId}, #{relationKind}, #{version}, #{updatedAt}
            )
            """)
    int insertIncident(IncidentDO incident);

    @Select("SELECT * FROM incident WHERE id = #{id}")
    IncidentDO selectById(@Param("id") UUID id);

    @Select("SELECT * FROM incident WHERE id = #{id} FOR UPDATE")
    IncidentDO selectByIdForUpdate(@Param("id") UUID id);

    @Update(
            """
            UPDATE incident
            SET version = version + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
              AND version = #{expectedVersion}
            """)
    int bumpVersion(
            @Param("id") UUID id,
            @Param("expectedVersion") long expectedVersion,
            @Param("updatedAt") Instant updatedAt);

    @Update(
            """
            UPDATE incident
            SET primary_warning_id = #{primaryWarningId},
                version = version + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
              AND version = #{expectedVersion}
            """)
    int updatePrimaryWarning(
            @Param("id") UUID id,
            @Param("expectedVersion") long expectedVersion,
            @Param("primaryWarningId") UUID primaryWarningId,
            @Param("updatedAt") Instant updatedAt);

    @Update(
            """
            UPDATE incident
            SET current_risk = #{currentRisk},
                version = version + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
              AND version = #{expectedVersion}
            """)
    int updateCurrentRisk(
            @Param("id") UUID id,
            @Param("expectedVersion") long expectedVersion,
            @Param("currentRisk") String currentRisk,
            @Param("updatedAt") Instant updatedAt);

    @Update(
            """
            UPDATE incident
            SET phase = #{nextPhase},
                version = version + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
              AND version = #{expectedVersion}
            """)
    int transitionPhase(
            @Param("id") UUID id,
            @Param("expectedVersion") long expectedVersion,
            @Param("nextPhase") String nextPhase,
            @Param("updatedAt") Instant updatedAt);

    @Select(
            """
            SELECT inc.id AS incident_id,
                   inc.campus_id,
                   c.code AS campus_code,
                   c.name AS campus_name,
                   ir.location AS location_summary,
                   inc.phase,
                   inc.current_risk,
                   inc.primary_warning_id,
                   pw.kind AS primary_warning_kind,
                   pw.title AS primary_warning_title,
                   pw.first_published_at AS primary_warning_first_published_at,
                   inc.accepted_at,
                   inc.accepted_by,
                   acc.display_name AS accepted_by_name,
                   inc.intake_report_id,
                   inc.first_reported_at,
                   inc.predecessor_id,
                   inc.relation_kind,
                   (SELECT COUNT(*) FROM report_incident_link ril WHERE ril.incident_id = inc.id AND ril.valid_to IS NULL) AS report_count,
                   (SELECT COUNT(*) FROM risk_decision rd WHERE rd.incident_id = inc.id) AS risk_decision_count,
                   inc.version
            FROM incident inc
            INNER JOIN campus c ON c.id = inc.campus_id
            INNER JOIN account acc ON acc.id = inc.accepted_by
            LEFT JOIN incident_report ir ON ir.id = inc.intake_report_id
            LEFT JOIN notice pw ON pw.id = inc.primary_warning_id
            WHERE inc.id = #{incidentId}
            """)
    IncidentSummaryRow selectSummaryById(@Param("incidentId") UUID incidentId);

    @Select(
            """
            <script>
            SELECT inc.id AS incident_id,
                   inc.campus_id,
                   c.code AS campus_code,
                   c.name AS campus_name,
                   ir.location AS location_summary,
                   inc.phase,
                   inc.current_risk,
                   inc.primary_warning_id,
                   pw.kind AS primary_warning_kind,
                   pw.title AS primary_warning_title,
                   pw.first_published_at AS primary_warning_first_published_at,
                   inc.accepted_at,
                   inc.accepted_by,
                   acc.display_name AS accepted_by_name,
                   inc.intake_report_id,
                   inc.first_reported_at,
                   inc.predecessor_id,
                   inc.relation_kind,
                   (SELECT COUNT(*) FROM report_incident_link ril WHERE ril.incident_id = inc.id AND ril.valid_to IS NULL) AS report_count,
                   (SELECT COUNT(*) FROM risk_decision rd WHERE rd.incident_id = inc.id) AS risk_decision_count,
                   inc.version
            FROM incident inc
            INNER JOIN campus c ON c.id = inc.campus_id
            INNER JOIN account acc ON acc.id = inc.accepted_by
            LEFT JOIN incident_report ir ON ir.id = inc.intake_report_id
            LEFT JOIN notice pw ON pw.id = inc.primary_warning_id
            WHERE inc.campus_id IN
            <foreach item="cid" collection="campusIds" open="(" separator="," close=")">
                #{cid}
            </foreach>
              <if test="phase != null">
                AND inc.phase = #{phase}
              </if>
              <if test="riskFilter == 'UNSET'">
                AND inc.current_risk IS NULL
              </if>
              <if test="riskFilter != null and riskFilter != 'UNSET'">
                AND inc.current_risk = #{riskFilter}
              </if>
            ORDER BY inc.accepted_at DESC, inc.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<IncidentSummaryRow> selectIncidentPage(
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("phase") String phase,
            @Param("riskFilter") String riskFilter,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Select(
            """
            <script>
            SELECT COUNT(*)
            FROM incident inc
            WHERE inc.campus_id IN
            <foreach item="cid" collection="campusIds" open="(" separator="," close=")">
                #{cid}
            </foreach>
              <if test="phase != null">
                AND inc.phase = #{phase}
              </if>
              <if test="riskFilter == 'UNSET'">
                AND inc.current_risk IS NULL
              </if>
              <if test="riskFilter != null and riskFilter != 'UNSET'">
                AND inc.current_risk = #{riskFilter}
              </if>
            </script>
            """)
    long countIncidentPage(
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("phase") String phase,
            @Param("riskFilter") String riskFilter);
}
