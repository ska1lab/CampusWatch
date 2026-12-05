package com.campuswatch.module.confirmation.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record ConfirmActionDraftRequest(
        @NotNull(message = "revisionNo 不能为空") @Min(value = 1, message = "revisionNo 必须 >= 1")
                Integer revisionNo,
        @NotNull(message = "expectedTargetVersion 不能为空")
                @Min(value = 0, message = "expectedTargetVersion 不能为负数")
                Long expectedTargetVersion,
        String reviewedAudienceDigest,
        List<String> selectedItemIds) {

    public ConfirmActionDraftRequest(
            Integer revisionNo, Long expectedTargetVersion, String reviewedAudienceDigest) {
        this(revisionNo, expectedTargetVersion, reviewedAudienceDigest, null);
    }
}
