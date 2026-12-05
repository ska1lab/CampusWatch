package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.ReportAttachmentDO;
import com.campuswatch.module.incident.dal.dataobject.ReportAttachmentRow;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReportAttachmentMapper {

    @Insert(
            """
            INSERT INTO report_attachment (id, report_id, supplement_id, asset_id, created_at)
            VALUES (#{id}, #{reportId}, #{supplementId}, #{assetId}, #{createdAt})
            ON CONFLICT (report_id, asset_id) DO NOTHING
            """)
    int insertAttachmentIgnoreDuplicate(ReportAttachmentDO attachment);

    @Select(
            """
            SELECT ra.report_id,
                   ra.supplement_id,
                   ra.asset_id AS file_id,
                   fa.original_filename,
                   fa.media_type,
                   fa.size,
                   ra.created_at
            FROM report_attachment ra
            INNER JOIN file_asset fa ON fa.id = ra.asset_id
            WHERE ra.report_id = #{reportId}
            ORDER BY ra.created_at ASC, ra.id ASC
            """)
    List<ReportAttachmentRow> selectByReportId(@Param("reportId") UUID reportId);

    @Select(
            """
            <script>
            SELECT ra.report_id,
                   ra.supplement_id,
                   ra.asset_id AS file_id,
                   fa.original_filename,
                   fa.media_type,
                   fa.size,
                   ra.created_at
            FROM report_attachment ra
            INNER JOIN file_asset fa ON fa.id = ra.asset_id
            WHERE ra.report_id IN
            <foreach item="rid" collection="reportIds" open="(" separator="," close=")">
                #{rid}
            </foreach>
            ORDER BY ra.created_at ASC, ra.id ASC
            </script>
            """)
    List<ReportAttachmentRow> selectByReportIds(@Param("reportIds") Collection<UUID> reportIds);

    @Select(
            """
            SELECT DISTINCT r.occurred_campus_id
            FROM report_attachment ra
            INNER JOIN incident_report r ON r.id = ra.report_id
            WHERE ra.asset_id = #{assetId}
            UNION
            SELECT DISTINCT inc.campus_id
            FROM report_attachment ra
            INNER JOIN report_incident_link ril ON ril.report_id = ra.report_id AND ril.valid_to IS NULL
            INNER JOIN incident inc ON inc.id = ril.incident_id
            WHERE ra.asset_id = #{assetId}
            """)
    List<UUID> selectRelatedCampusIdsByAssetId(@Param("assetId") UUID assetId);

    @Select(
            """
            SELECT DISTINCT ril.incident_id
            FROM report_attachment ra
            INNER JOIN report_incident_link ril ON ril.report_id = ra.report_id AND ril.valid_to IS NULL
            WHERE ra.asset_id = #{assetId}
            """)
    List<UUID> selectRelatedIncidentIdsByAssetId(@Param("assetId") UUID assetId);

    @Select(
            """
            SELECT ra.report_id,
                   ra.supplement_id,
                   ra.asset_id AS file_id,
                   fa.original_filename,
                   fa.media_type,
                   fa.size,
                   ra.created_at
            FROM report_attachment ra
            INNER JOIN report_incident_link ril ON ril.report_id = ra.report_id AND ril.valid_to IS NULL
            INNER JOIN file_asset fa ON fa.id = ra.asset_id
            WHERE ril.incident_id = #{incidentId}
            ORDER BY ra.created_at ASC, ra.id ASC
            """)
    List<ReportAttachmentRow> selectByIncidentId(@Param("incidentId") UUID incidentId);
}
