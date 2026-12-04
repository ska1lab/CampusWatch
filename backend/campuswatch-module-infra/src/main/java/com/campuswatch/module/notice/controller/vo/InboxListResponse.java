package com.campuswatch.module.notice.controller.vo;

import java.util.List;

public record InboxListResponse(
        int page,
        int size,
        long total,
        long unreadCount,
        long pendingAckCount,
        List<InboxListItemVO> items) {}
