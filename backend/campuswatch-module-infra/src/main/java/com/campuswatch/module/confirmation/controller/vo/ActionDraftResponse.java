package com.campuswatch.module.confirmation.controller.vo;

import com.campuswatch.module.identity.controller.vo.CampusResponderVO;
import java.util.List;
import java.util.UUID;

public record ActionDraftResponse(
        UUID draftId,
        String origin,
        String actionType,
        UUID targetRef,
        String status,
        int currentRevisionNo,
        UUID authorId,
        String createdAt,
        String updatedAt,
        Object currentPayload,
        List<DraftRevisionVO> revisions,
        AudiencePreviewVO audiencePreview,
        ActionConfirmationResponse latestConfirmation,
        UUID sourceRunId,
        UUID dismissedBy,
        String dismissedAt,
        String dismissReason,
        List<DraftCitationVO> citations,
        boolean hasInvalidCriticalCitations,
        List<CampusResponderVO> eligibleResponders) {

    public ActionDraftResponse(
            UUID draftId,
            String origin,
            String actionType,
            UUID targetRef,
            String status,
            int currentRevisionNo,
            UUID authorId,
            String createdAt,
            String updatedAt,
            Object currentPayload,
            List<DraftRevisionVO> revisions,
            AudiencePreviewVO audiencePreview,
            ActionConfirmationResponse latestConfirmation) {
        this(
                draftId,
                origin,
                actionType,
                targetRef,
                status,
                currentRevisionNo,
                authorId,
                createdAt,
                updatedAt,
                currentPayload,
                revisions,
                audiencePreview,
                latestConfirmation,
                null,
                null,
                null,
                null,
                List.of(),
                false,
                null);
    }
}
