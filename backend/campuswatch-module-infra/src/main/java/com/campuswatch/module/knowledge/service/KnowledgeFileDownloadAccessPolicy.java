package com.campuswatch.module.knowledge.service;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.file.service.FileDownloadAccessPolicy;
import com.campuswatch.module.file.service.FilePurpose;
import com.campuswatch.module.knowledge.dal.KbVersionMapper;
import com.campuswatch.module.knowledge.dal.dataobject.KbVersionDO;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Enforces relationship- and campus-scoped download authorization for KNOWLEDGE_SOURCE files.
 */
@Component
public class KnowledgeFileDownloadAccessPolicy implements FileDownloadAccessPolicy {

    private final KbVersionMapper kbVersionMapper;
    private final Clock clock;

    public KnowledgeFileDownloadAccessPolicy(KbVersionMapper kbVersionMapper, Clock clock) {
        this.kbVersionMapper = kbVersionMapper;
        this.clock = clock;
    }

    @Override
    public boolean supports(FilePurpose purpose) {
        return purpose == FilePurpose.KNOWLEDGE_SOURCE;
    }

    @Override
    public boolean canDownload(AuthenticatedActor actor, FileAssetSnapshot asset) {
        List<KbVersionDO> versions = kbVersionMapper.selectByFileId(asset.fileId());
        if (versions.isEmpty()) {
            // Staging file not yet bound to any knowledge version: uploader-only (checked in FileAssetService)
            return false;
        }
        Instant now = clock.instant();
        for (KbVersionDO version : versions) {
            List<UUID> versionCampuses = kbVersionMapper.selectCampusIdsByVersionId(version.getId());
            if (actor.isDutyAdmin()) {
                if (isAllCampuses(version)
                        || versionCampuses.stream().anyMatch(actor::hasCampusGrant)) {
                    return true;
                }
            } else if (isActiveReadyAndValid(version, now)) {
                if (actor.isResponder()) {
                    if (isAllCampuses(version) || versionCampuses.contains(actor.homeCampusId())) {
                        return true;
                    }
                } else if (actor.isStudentStaff()) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean isAllCampuses(KbVersionDO version) {
        return KnowledgeScopeType.ALL_CAMPUSES.name().equals(version.getScopeType());
    }

    static boolean isActiveReadyAndValid(KbVersionDO version, Instant asOf) {
        if (!KnowledgeVersionStatus.ACTIVE.name().equals(version.getStatus())) {
            return false;
        }
        if (!KnowledgeIndexStatus.READY.name().equals(version.getIndexStatus())) {
            return false;
        }
        if (version.getValidFrom() != null && version.getValidFrom().isAfter(asOf)) {
            return false;
        }
        return version.getValidUntil() == null || version.getValidUntil().isAfter(asOf);
    }
}
