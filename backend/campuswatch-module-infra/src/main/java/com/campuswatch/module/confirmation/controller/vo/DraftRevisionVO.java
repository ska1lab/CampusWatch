package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record DraftRevisionVO(
        int revisionNo,
        UUID editorId,
        String editReason,
        String createdAt,
        NoticeDraftPayloadVO payload) {}
