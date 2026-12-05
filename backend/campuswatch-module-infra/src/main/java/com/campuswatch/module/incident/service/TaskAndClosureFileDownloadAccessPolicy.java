package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.file.service.FileDownloadAccessPolicy;
import com.campuswatch.module.file.service.FilePurpose;
import com.campuswatch.module.incident.dal.IncidentClosureMapper;
import com.campuswatch.module.incident.dal.TaskFeedbackMapper;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Relationship-scoped download authorization for FEEDBACK_ATTACHMENT and VERIFICATION_EVIDENCE
 * files. Uploader access is already granted in FileAssetService.
 */
@Component
public class TaskAndClosureFileDownloadAccessPolicy implements FileDownloadAccessPolicy {

    private final TaskFeedbackMapper feedbackMapper;
    private final IncidentClosureMapper closureMapper;

    public TaskAndClosureFileDownloadAccessPolicy(
            TaskFeedbackMapper feedbackMapper, IncidentClosureMapper closureMapper) {
        this.feedbackMapper = feedbackMapper;
        this.closureMapper = closureMapper;
    }

    @Override
    public boolean supports(FilePurpose purpose) {
        return purpose == FilePurpose.FEEDBACK_ATTACHMENT
                || purpose == FilePurpose.VERIFICATION_EVIDENCE;
    }

    @Override
    public boolean canDownload(AuthenticatedActor actor, FileAssetSnapshot asset) {
        if (asset.purpose() == FilePurpose.FEEDBACK_ATTACHMENT) {
            if (actor.isDutyAdmin()) {
                List<UUID> campuses =
                        feedbackMapper.selectRelatedCampusIdsByAssetId(asset.fileId());
                return !campuses.isEmpty() && campuses.stream().anyMatch(actor::hasCampusGrant);
            }
            if (actor.isResponder()) {
                return feedbackMapper.existsTaskAssignedToResponderForAsset(
                        asset.fileId(), actor.accountId());
            }
            return false;
        }
        if (asset.purpose() == FilePurpose.VERIFICATION_EVIDENCE) {
            if (actor.isDutyAdmin()) {
                List<UUID> campuses = closureMapper.selectRelatedCampusIdsByAssetId(asset.fileId());
                return !campuses.isEmpty() && campuses.stream().anyMatch(actor::hasCampusGrant);
            }
            return false;
        }
        return false;
    }
}
