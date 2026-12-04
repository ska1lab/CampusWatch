package com.campuswatch.module.confirmation.controller.vo;

import com.campuswatch.framework.common.security.ActorRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record NoticeDraftPayloadVO(
        @NotBlank(message = "noticeKind 不能为空") String noticeKind,
        @NotBlank(message = "deliveryKind 不能为空") String deliveryKind,
        @NotBlank(message = "标题不能为空") @Size(max = 200, message = "标题长度不能超过 200 字符") String title,
        @NotBlank(message = "正文不能为空") @Size(max = 4000, message = "正文长度不能超过 4000 字符") String body,
        @NotEmpty(message = "请至少选择一个目标校区") List<UUID> campusIds,
        @NotEmpty(message = "请至少选择一个目标角色") List<ActorRole> targetRoles,
        Boolean needsAck) {}
