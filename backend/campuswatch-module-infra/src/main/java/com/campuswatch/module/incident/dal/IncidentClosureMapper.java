package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.IncidentClosureDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentClosureRow;
import com.campuswatch.module.incident.dal.dataobject.ReportAttachmentRow;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface IncidentClosureMapper {

    @Insert(
            """
            INSERT INTO incident_closure (
                incident_id, mode, verified_evidence_refs, conclusion,
                no_task_reason, confirmation_id, closed_by, closed_at, fact_cutoff
            ) VALUES (
                #{incidentId}, #{mode}, CAST(#{verifiedEvidenceRefs} AS jsonb), #{conclusion},
                #{noTaskReason}, #{confirmationId}, #{closedBy}, #{closedAt}, #{factCutoff}
            )
            """)
    int insertClosure(IncidentClosureDO closure);

    @Insert(
            """
            INSERT INTO closure_attachment (incident_id, asset_id, created_at)
            VALUES (#{incidentId}, #{assetId}, #{createdAt})
            ON CONFLICT (incident_id, asset_id) DO NOTHING
            """)
    int insertAttachmentIgnoreDuplicate(
            @Param("incidentId") UUID incidentId,
            @Param("assetId") UUID assetId,
            @Param("createdAt") Instant createdAt);

    @Select(
            """
            SELECT cl.incident_id,
                   cl.mode,
                   cl.verified_evidence_refs::text AS verified_evidence_refs,
                   cl.conclusion,
                   cl.no_task_reason,
                   cl.confirmation_id,
                   cl.closed_by,
                   acc.display_name AS closed_by_name,
                   cl.closed_at,
                   cl.fact_cutoff
            FROM incident_closure cl
            INNER JOIN account acc ON acc.id = cl.closed_by
            WHERE cl.incident_id = #{incidentId}
            """)
    IncidentClosureRow selectRowByIncidentId(@Param("incidentId") UUID incidentId);

    @Select(
            """
            SELECT ca.incident_id AS report_id,
                   NULL::uuid AS supplement_id,
                   a.id AS file_id,
                   a.original_filename,
                   a.media_type,
                   a.size,
                   ca.created_at
            FROM closure_attachment ca
            INNER JOIN file_asset a ON a.id = ca.asset_id
            WHERE ca.incident_id = #{incidentId}
            ORDER BY ca.created_at ASC, ca.asset_id ASC
            """)
    List<ReportAttachmentRow> selectAttachmentsByIncidentId(@Param("incidentId") UUID incidentId);

    @Select(
            """
            SELECT DISTINCT inc.campus_id
            FROM closure_attachment ca
            INNER JOIN incident inc ON inc.id = ca.incident_id
            WHERE ca.asset_id = #{assetId}
            """)
    List<UUID> selectRelatedCampusIdsByAssetId(@Param("assetId") UUID assetId);
}
