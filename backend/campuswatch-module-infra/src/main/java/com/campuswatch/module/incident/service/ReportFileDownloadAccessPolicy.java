package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.file.service.FileDownloadAccessPolicy;
import com.campuswatch.module.file.service.FilePurpose;
import com.campuswatch.module.incident.dal.IncidentTaskMapper;
import com.campuswatch.module.incident.dal.ReportAttachmentMapper;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Enforces relationship- and campus-scoped download authorization for REPORT_ATTACHMENT files.
 * Uploader access is already granted in FileAssetService; non-uploader access is granted to:
 * 1) DUTY_ADMIN holding campus grants for the report's occurred campus or linked incident's campus;
 * 2) RESPONDER currently assigned an active (non-cancelled) task on a linked incident.
 * Other reporters and non-assigned responders receive 404.
 */
@Component
public class ReportFileDownloadAccessPolicy implements FileDownloadAccessPolicy {

    private final ReportAttachmentMapper reportAttachmentMapper;
    private final IncidentTaskMapper incidentTaskMapper;

    public ReportFileDownloadAccessPolicy(
            ReportAttachmentMapper reportAttachmentMapper, IncidentTaskMapper incidentTaskMapper) {
        this.reportAttachmentMapper = reportAttachmentMapper;
        this.incidentTaskMapper = incidentTaskMapper;
    }

    @Override
    public boolean supports(FilePurpose purpose) {
        return purpose == FilePurpose.REPORT_ATTACHMENT;
    }

    @Override
    public boolean canDownload(AuthenticatedActor actor, FileAssetSnapshot asset) {
        if (actor.isDutyAdmin()) {
            List<UUID> relatedCampuses =
                    reportAttachmentMapper.selectRelatedCampusIdsByAssetId(asset.fileId());
            if (relatedCampuses.isEmpty()) {
                return false;
            }
            return relatedCampuses.stream().anyMatch(actor::hasCampusGrant);
        }
        if (actor.isResponder()) {
            List<UUID> relatedIncidents =
                    reportAttachmentMapper.selectRelatedIncidentIdsByAssetId(asset.fileId());
            if (relatedIncidents.isEmpty()) {
                return false;
            }
            return relatedIncidents.stream()
                    .anyMatch(
                            incId ->
                                    incidentTaskMapper.existsActiveTaskForIncidentAndAssignee(
                                            incId, actor.accountId()));
        }
        return false;
    }
}
