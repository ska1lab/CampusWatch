package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record ReportAttachmentVO(
        UUID fileId, String originalFilename, String mediaType, long size, String createdAt) {}
