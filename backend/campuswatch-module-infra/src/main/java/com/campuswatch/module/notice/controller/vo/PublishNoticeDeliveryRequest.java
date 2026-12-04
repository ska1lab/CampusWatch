package com.campuswatch.module.notice.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record PublishNoticeDeliveryRequest(
        @NotBlank(message = "deliveryKind 不能为空") String deliveryKind,
        @NotNull(message = "confirmationId 不能为空") UUID confirmationId,
        @NotNull(message = "expectedNoticeVersion 不能为空")
                @Min(value = 0, message = "expectedNoticeVersion 不能为负数")
                Long expectedNoticeVersion) {}
