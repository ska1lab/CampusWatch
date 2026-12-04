package com.campuswatch.module.notice.controller.vo;

import java.util.List;

public record NoticeListResponse(
        int page,
        int size,
        long total,
        List<NoticeListItemVO> items) {}
