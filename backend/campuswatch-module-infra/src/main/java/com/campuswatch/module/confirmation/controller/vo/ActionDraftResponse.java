package com.campuswatch.module.confirmation.controller.vo;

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
        NoticeDraftPayloadVO currentPayload,
        List<DraftRevisionVO> revisions,
        AudiencePreviewVO audiencePreview,
        ActionConfirmationResponse latestConfirmation) {}
