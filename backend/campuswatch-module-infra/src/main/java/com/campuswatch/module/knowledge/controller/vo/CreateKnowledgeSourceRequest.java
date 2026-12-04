package com.campuswatch.module.knowledge.controller.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateKnowledgeSourceRequest(
        @NotBlank(message = "来源编码不能为空") @Size(min = 2, max = 64, message = "来源编码长度须为 2-64 字符")
                String sourceCode,
        @NotBlank(message = "资料标题不能为空") @Size(max = 200, message = "资料标题不能超过 200 字符")
                String title,
        @NotBlank(message = "发布单位不能为空") @Size(max = 128, message = "发布单位不能超过 128 字符")
                String publisher,
        @NotBlank(message = "公开来源说明不能为空") @Size(max = 255, message = "公开来源说明不能超过 255 字符")
                String publicOrigin,
        @Size(max = 1000, message = "资料摘要不能超过 1000 字符") String summary) {}
