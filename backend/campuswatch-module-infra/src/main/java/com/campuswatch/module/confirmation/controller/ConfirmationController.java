package com.campuswatch.module.confirmation.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.module.confirmation.controller.vo.ActionConfirmationResponse;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/confirmations")
public class ConfirmationController {

    private final ActionDraftService actionDraftService;

    public ConfirmationController(ActionDraftService actionDraftService) {
        this.actionDraftService = actionDraftService;
    }

    @GetMapping("/{confirmationId}")
    public ActionConfirmationResponse getConfirmation(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID confirmationId) {
        return actionDraftService.getConfirmation(actor, confirmationId);
    }
}
