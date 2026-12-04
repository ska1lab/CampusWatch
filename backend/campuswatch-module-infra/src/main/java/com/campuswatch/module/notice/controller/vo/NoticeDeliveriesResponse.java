package com.campuswatch.module.notice.controller.vo;

import java.util.List;

public record NoticeDeliveriesResponse(
        NoticeHeaderVO notice,
        List<NoticeDeliveryVO> items) {}
