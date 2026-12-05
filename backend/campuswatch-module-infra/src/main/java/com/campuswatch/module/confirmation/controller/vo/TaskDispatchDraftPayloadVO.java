package com.campuswatch.module.confirmation.controller.vo;

import java.util.List;

public record TaskDispatchDraftPayloadVO(String note, List<TaskDraftItemVO> items) {}
