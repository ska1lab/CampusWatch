package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.IncidentReportDO;
import com.campuswatch.module.incident.dal.dataobject.ReportSummaryRow;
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
public interface IncidentReportMapper {

    @Insert(
            """
            INSERT INTO incident_report (
                id, reporter_id, occurred_campus_id, location, description,
                observed_at, submitted_at, source_delivery_id, review_status,
                review_reason, reviewed_by, reviewed_at, version, updated_at
            ) VALUES (
                #{id}, #{reporterId}, #{occurredCampusId}, #{location}, #{description},
                #{observedAt}, #{submittedAt}, #{sourceDeliveryId}, #{reviewStatus},
                #{reviewReason}, #{reviewedBy}, #{reviewedAt}, #{version}, #{updatedAt}
            )
            """)
    int insertReport(IncidentReportDO report);

    @Select("SELECT * FROM incident_report WHERE id = #{id}")
    IncidentReportDO selectById(@Param("id") UUID id);

    @Select("SELECT * FROM incident_report WHERE id = #{id} FOR UPDATE")
    IncidentReportDO selectByIdForUpdate(@Param("id") UUID id);

    @Update("UPDATE incident_report SET version = version + 1, updated_at = #{at} WHERE id = #{id} AND version = #{version}")
    int bumpVersion(@Param("id") UUID id, @Param("version") long version, @Param("at") Instant at);

    @Update(
            """
            UPDATE incident_report
            SET review_status = #{reviewStatus},
                review_reason = #{reviewReason},
                reviewed_by = #{reviewedBy},
                reviewed_at = #{reviewedAt},
                version = version + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
              AND version = #{expectedVersion}
            """)
    int updateReview(
            @Param("id") UUID id,
            @Param("expectedVersion") long expectedVersion,
            @Param("reviewStatus") String reviewStatus,
            @Param("reviewReason") String reviewReason,
            @Param("reviewedBy") UUID reviewedBy,
            @Param("reviewedAt") Instant reviewedAt,
            @Param("updatedAt") Instant updatedAt);

    @Update(
            """
            UPDATE incident_report
            SET review_status = #{reviewStatus},
                version = version + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
              AND version = #{expectedVersion}
            """)
    int advanceAfterSupplement(
            @Param("id") UUID id,
            @Param("expectedVersion") long expectedVersion,
            @Param("reviewStatus") String reviewStatus,
            @Param("updatedAt") Instant updatedAt);

    @Select(
            """
            SELECT r.id AS report_id,
                   r.reporter_id,
                   rep.display_name AS reporter_name,
                   r.occurred_campus_id,
                   c.code AS occurred_campus_code,
                   c.name AS occurred_campus_name,
                   r.location,
                   r.description,
                   r.observed_at,
                   r.submitted_at,
                   r.source_delivery_id,
                   nd.notice_id AS source_notice_id,
                   nd.title AS source_notice_title,
                   n.kind AS source_notice_kind,
                   nd.seq AS source_delivery_seq,
                   nd.published_at AS source_delivery_published_at,
                   r.review_status,
                   r.review_reason,
                   r.reviewed_by,
                   rev.display_name AS reviewed_by_name,
                   r.reviewed_at,
                   ril.id AS current_link_id,
                   ril.incident_id AS current_incident_id,
                   inc.campus_id AS current_incident_campus_id,
                   incc.name AS current_incident_campus_name,
                   inc.phase AS current_incident_phase,
                   inc.current_risk AS current_incident_risk,
                   inc.accepted_at AS current_incident_accepted_at,
                   pw.title AS current_incident_primary_warning_title,
                   ril.valid_from AS current_linked_at,
                   ril.reason AS current_link_reason,
                   (SELECT COUNT(*) FROM report_attachment ra WHERE ra.report_id = r.id) AS attachment_count,
                   (SELECT COUNT(*) FROM report_supplement rs WHERE rs.report_id = r.id) AS supplement_count,
                   r.version
            FROM incident_report r
            INNER JOIN account rep ON rep.id = r.reporter_id
            INNER JOIN campus c ON c.id = r.occurred_campus_id
            LEFT JOIN notice_delivery nd ON nd.id = r.source_delivery_id
            LEFT JOIN notice n ON n.id = nd.notice_id
            LEFT JOIN account rev ON rev.id = r.reviewed_by
            LEFT JOIN report_incident_link ril ON ril.report_id = r.id AND ril.valid_to IS NULL
            LEFT JOIN incident inc ON inc.id = ril.incident_id
            LEFT JOIN campus incc ON incc.id = inc.campus_id
            LEFT JOIN notice pw ON pw.id = inc.primary_warning_id
            WHERE r.id = #{reportId}
            """)
    ReportSummaryRow selectSummaryById(@Param("reportId") UUID reportId);

    @Select(
            """
            <script>
            SELECT r.id AS report_id,
                   r.reporter_id,
                   rep.display_name AS reporter_name,
                   r.occurred_campus_id,
                   c.code AS occurred_campus_code,
                   c.name AS occurred_campus_name,
                   r.location,
                   r.description,
                   r.observed_at,
                   r.submitted_at,
                   r.source_delivery_id,
                   nd.notice_id AS source_notice_id,
                   nd.title AS source_notice_title,
                   n.kind AS source_notice_kind,
                   nd.seq AS source_delivery_seq,
                   nd.published_at AS source_delivery_published_at,
                   r.review_status,
                   r.review_reason,
                   r.reviewed_by,
                   rev.display_name AS reviewed_by_name,
                   r.reviewed_at,
                   ril.id AS current_link_id,
                   ril.incident_id AS current_incident_id,
                   inc.campus_id AS current_incident_campus_id,
                   incc.name AS current_incident_campus_name,
                   inc.phase AS current_incident_phase,
                   inc.current_risk AS current_incident_risk,
                   inc.accepted_at AS current_incident_accepted_at,
                   pw.title AS current_incident_primary_warning_title,
                   ril.valid_from AS current_linked_at,
                   ril.reason AS current_link_reason,
                   (SELECT COUNT(*) FROM report_attachment ra WHERE ra.report_id = r.id) AS attachment_count,
                   (SELECT COUNT(*) FROM report_supplement rs WHERE rs.report_id = r.id) AS supplement_count,
                   r.version
            FROM incident_report r
            INNER JOIN account rep ON rep.id = r.reporter_id
            INNER JOIN campus c ON c.id = r.occurred_campus_id
            LEFT JOIN notice_delivery nd ON nd.id = r.source_delivery_id
            LEFT JOIN notice n ON n.id = nd.notice_id
            LEFT JOIN account rev ON rev.id = r.reviewed_by
            LEFT JOIN report_incident_link ril ON ril.report_id = r.id AND ril.valid_to IS NULL
            LEFT JOIN incident inc ON inc.id = ril.incident_id
            LEFT JOIN campus incc ON incc.id = inc.campus_id
            LEFT JOIN notice pw ON pw.id = inc.primary_warning_id
            WHERE 1 = 1
              <if test="reporterId != null">
                AND r.reporter_id = #{reporterId}
              </if>
              <if test="campusIds != null and !campusIds.isEmpty()">
                AND r.occurred_campus_id IN
                <foreach item="cid" collection="campusIds" open="(" separator="," close=")">
                    #{cid}
                </foreach>
              </if>
              <if test="reviewStatus != null">
                AND r.review_status = #{reviewStatus}
              </if>
              <if test="incidentId != null">
                AND ril.incident_id = #{incidentId}
              </if>
            ORDER BY r.submitted_at DESC, r.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ReportSummaryRow> selectReportPage(
            @Param("reporterId") UUID reporterId,
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("reviewStatus") String reviewStatus,
            @Param("incidentId") UUID incidentId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Select(
            """
            <script>
            SELECT COUNT(*)
            FROM incident_report r
            LEFT JOIN report_incident_link ril ON ril.report_id = r.id AND ril.valid_to IS NULL
            WHERE 1 = 1
              <if test="reporterId != null">
                AND r.reporter_id = #{reporterId}
              </if>
              <if test="campusIds != null and !campusIds.isEmpty()">
                AND r.occurred_campus_id IN
                <foreach item="cid" collection="campusIds" open="(" separator="," close=")">
                    #{cid}
                </foreach>
              </if>
              <if test="reviewStatus != null">
                AND r.review_status = #{reviewStatus}
              </if>
              <if test="incidentId != null">
                AND ril.incident_id = #{incidentId}
              </if>
            </script>
            """)
    long countReportPage(
            @Param("reporterId") UUID reporterId,
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("reviewStatus") String reviewStatus,
            @Param("incidentId") UUID incidentId);
}
