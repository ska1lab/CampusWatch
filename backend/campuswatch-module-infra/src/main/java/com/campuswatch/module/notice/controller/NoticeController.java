package com.campuswatch.module.notice.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import com.campuswatch.module.notice.controller.vo.DeliveryRecipientsResponse;
import com.campuswatch.module.notice.controller.vo.NoticeDeliveriesResponse;
import com.campuswatch.module.notice.controller.vo.NoticeListResponse;
import com.campuswatch.module.notice.controller.vo.PublishNoticeDeliveryRequest;
import com.campuswatch.module.notice.controller.vo.PublishNoticeDeliveryResponse;
import com.campuswatch.module.notice.service.NoticeDeliveryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notices")
public class NoticeController {

    private final NoticeDeliveryService noticeDeliveryService;

    public NoticeController(NoticeDeliveryService noticeDeliveryService) {
        this.noticeDeliveryService = noticeDeliveryService;
    }

    @GetMapping
    public NoticeListResponse listNotices(
            @CurrentActor AuthenticatedActor actor,
            @RequestParam(required = false) UUID campusId,
            @RequestParam(required = false) String kind,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return noticeDeliveryService.listNotices(actor, campusId, kind, page, size);
    }

    @PostMapping("/{noticeId}/deliveries")
    public ResponseEntity<PublishNoticeDeliveryResponse> publishDelivery(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID noticeId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody PublishNoticeDeliveryRequest request,
            HttpServletRequest httpRequest) {
        PublishNoticeDeliveryResponse response =
                noticeDeliveryService.publishDelivery(
                        actor,
                        noticeId,
                        request,
                        idempotencyKey,
                        TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = response.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping("/{noticeId}/deliveries")
    public NoticeDeliveriesResponse listDeliveries(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID noticeId) {
        return noticeDeliveryService.listNoticeDeliveries(actor, noticeId);
    }

    @GetMapping("/{noticeId}/deliveries/{deliveryId}/recipients")
    public DeliveryRecipientsResponse listDeliveryRecipients(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID noticeId,
            @PathVariable UUID deliveryId,
            @RequestParam(required = false) UUID campusId,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "50") int size) {
        return noticeDeliveryService.listDeliveryRecipients(
                actor, noticeId, deliveryId, campusId, status, page, size);
    }
}
