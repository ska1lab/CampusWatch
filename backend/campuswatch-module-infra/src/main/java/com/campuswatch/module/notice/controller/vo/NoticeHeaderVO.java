package com.campuswatch.module.notice.controller.vo;

import java.util.UUID;

public record NoticeHeaderVO(
        UUID noticeId,
        String kind,
        String title,
        UUID issuedBy,
        String issuedByName,
        String firstPublishedAt,
        long version) {}
