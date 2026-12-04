package com.campuswatch.module.notice.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.module.notice.controller.vo.InboxDetailResponse;
import com.campuswatch.module.notice.controller.vo.InboxListResponse;
import com.campuswatch.module.notice.controller.vo.InboxReceiptResponse;
import com.campuswatch.module.notice.service.InboxService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/inbox")
public class InboxController {

    private final InboxService inboxService;

    public InboxController(InboxService inboxService) {
        this.inboxService = inboxService;
    }

    @GetMapping
    public InboxListResponse listInbox(
            @CurrentActor AuthenticatedActor actor,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return inboxService.listInbox(actor, status, page, size);
    }

    @GetMapping("/{deliveryId}")
    public InboxDetailResponse getDetail(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID deliveryId) {
        return inboxService.getDetail(actor, deliveryId);
    }

    @PutMapping("/{deliveryId}/read")
    public InboxReceiptResponse markRead(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID deliveryId) {
        return inboxService.markRead(actor, deliveryId);
    }

    @PutMapping("/{deliveryId}/acknowledgement")
    public InboxReceiptResponse acknowledge(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID deliveryId) {
        return inboxService.acknowledge(actor, deliveryId);
    }
}
