package com.campuswatch.module.assistance.controller.vo;

public record AssistantMissingFactVO(
        String field, String label, String prompt, boolean required) {}
