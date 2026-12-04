package com.campuswatch.module.notice.controller.vo;

import java.util.UUID;

public record PublishNoticeDeliveryResponse(
        boolean replayed,
        UUID receiptId,
        NoticeHeaderVO notice,
        NoticeDeliveryVO delivery) {}
