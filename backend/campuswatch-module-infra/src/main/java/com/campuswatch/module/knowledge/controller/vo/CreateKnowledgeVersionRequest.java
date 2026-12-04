package com.campuswatch.module.knowledge.controller.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreateKnowledgeVersionRequest(
        @NotBlank(message = "版本号 edition 不能为空") @Size(max = 64, message = "版本号长度不能超过 64 字符")
                String edition,
        @NotNull(message = "文件 ID 不能为空") UUID fileId,
        @NotBlank(message = "适用范围类型不能为空") String scopeType,
        List<UUID> campusIds,
        Instant validFrom,
        Instant validUntil,
        @Size(max = 1000, message = "变更说明不能超过 1000 字符") String changeSummary) {}
