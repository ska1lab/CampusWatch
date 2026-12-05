package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.ReportIncidentLinkDO;
import com.campuswatch.module.incident.dal.dataobject.ReportLinkRow;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ReportIncidentLinkMapper {

    @Insert(
            """
            INSERT INTO report_incident_link (
                id, report_id, incident_id, valid_from, valid_to, operator_id, reason
            ) VALUES (
                #{id}, #{reportId}, #{incidentId}, #{validFrom}, #{validTo}, #{operatorId}, #{reason}
            )
            """)
    int insertLink(ReportIncidentLinkDO link);

    @Select("SELECT * FROM report_incident_link WHERE report_id = #{reportId} AND valid_to IS NULL")
    ReportIncidentLinkDO selectActiveByReportId(@Param("reportId") UUID reportId);

    @Select("SELECT DISTINCT i.campus_id FROM report_incident_link l JOIN incident i ON i.id = l.incident_id WHERE l.report_id = #{reportId}")
    List<UUID> selectHistoryCampuses(@Param("reportId") UUID reportId);

    @Select("SELECT COUNT(*) FROM report_incident_link WHERE report_id = #{reportId}")
    long countHistory(@Param("reportId") UUID reportId);

    @Select("SELECT * FROM report_incident_link WHERE report_id = #{reportId} ORDER BY valid_from, id LIMIT #{limit} OFFSET #{offset}")
    List<ReportIncidentLinkDO> selectHistoryPage(@Param("reportId") UUID reportId,
            @Param("limit") int limit, @Param("offset") long offset);

    @Update("UPDATE report_incident_link SET valid_to = #{at} WHERE id = #{id} AND valid_to IS NULL")
    int endLink(@Param("id") UUID id, @Param("at") Instant at);

    @Select(
            """
            SELECT ril.id AS link_id,
                   r.id AS report_id,
                   r.reporter_id,
                   rep.display_name AS reporter_name,
                   r.location,
                   r.description,
                   r.observed_at,
                   r.submitted_at,
                   r.source_delivery_id,
                   nd.notice_id AS source_notice_id,
                   nd.title AS source_notice_title,
                   ril.valid_from AS linked_at,
                   ril.reason AS link_reason
            FROM report_incident_link ril
            INNER JOIN incident_report r ON r.id = ril.report_id
            INNER JOIN account rep ON rep.id = r.reporter_id
            LEFT JOIN notice_delivery nd ON nd.id = r.source_delivery_id
            WHERE ril.incident_id = #{incidentId}
              AND ril.valid_to IS NULL
            ORDER BY ril.valid_from ASC, r.submitted_at ASC, r.id ASC
            """)
    List<ReportLinkRow> selectActiveByIncidentId(@Param("incidentId") UUID incidentId);
}
