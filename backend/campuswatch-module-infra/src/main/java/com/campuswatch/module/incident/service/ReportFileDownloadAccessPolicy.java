package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.file.service.FileDownloadAccessPolicy;
import com.campuswatch.module.file.service.FilePurpose;
import com.campuswatch.module.incident.dal.ReportAttachmentMapper;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Enforces relationship- and campus-scoped download authorization for REPORT_ATTACHMENT files.
 * Uploader access is already granted in FileAssetService; non-uploader access is limited to
 * DUTY_ADMINs holding campus grants for the report's occurred campus or linked incident's campus.
 * Other reporters and responders without task authorization receive 404.
 */
@Component
public class ReportFileDownloadAccessPolicy implements FileDownloadAccessPolicy {

    private final ReportAttachmentMapper reportAttachmentMapper;

    public ReportFileDownloadAccessPolicy(ReportAttachmentMapper reportAttachmentMapper) {
        this.reportAttachmentMapper = reportAttachmentMapper;
    }

    @Override
    public boolean supports(FilePurpose purpose) {
        return purpose == FilePurpose.REPORT_ATTACHMENT;
    }

    @Override
    public boolean canDownload(AuthenticatedActor actor, FileAssetSnapshot asset) {
        if (!actor.isDutyAdmin()) {
            return false;
        }
        List<UUID> relatedCampuses =
                reportAttachmentMapper.selectRelatedCampusIdsByAssetId(asset.fileId());
        if (relatedCampuses.isEmpty()) {
            return false;
        }
        return relatedCampuses.stream().anyMatch(actor::hasCampusGrant);
    }
}
