package com.campuswatch.module.notice.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.notice.controller.vo.InboxDetailResponse;
import com.campuswatch.module.notice.controller.vo.InboxListItemVO;
import com.campuswatch.module.notice.controller.vo.InboxListResponse;
import com.campuswatch.module.notice.controller.vo.InboxReceiptResponse;
import com.campuswatch.module.notice.dal.NoticeRecipientMapper;
import com.campuswatch.module.notice.dal.dataobject.InboxItemRow;
import com.campuswatch.module.tracking.service.AuditTrailService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Personal inbox queries and independent read/acknowledgement receipt updates.
 */
@Service
public class InboxService {

    private static final Set<String> VALID_INBOX_STATUSES =
            Set.of("ALL", "UNREAD", "NEEDS_ACK", "ACKNOWLEDGED");
    private static final int PREVIEW_MAX_LENGTH = 120;

    private final NoticeRecipientMapper noticeRecipientMapper;
    private final AuditTrailService auditTrailService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public InboxService(
            NoticeRecipientMapper noticeRecipientMapper,
            AuditTrailService auditTrailService,
            ObjectMapper objectMapper,
            Clock clock) {
        this.noticeRecipientMapper = noticeRecipientMapper;
        this.auditTrailService = auditTrailService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public InboxListResponse listInbox(
            AuthenticatedActor actor, String status, int page, int size) {
        if (page < 1) {
            throw BizException.validationError("page 必须 >= 1");
        }
        if (size < 1 || size > 100) {
            throw BizException.validationError("size 必须在 1–100 之间");
        }
        String normalizedStatus = normalizeStatus(status);
        int offset = (page - 1) * size;

        List<InboxItemRow> rows =
                noticeRecipientMapper.selectInboxPage(
                        actor.accountId(), normalizedStatus, size, offset);
        long total = noticeRecipientMapper.countInboxPage(actor.accountId(), normalizedStatus);
        long unreadCount = noticeRecipientMapper.countInboxUnread(actor.accountId());
        long pendingAckCount = noticeRecipientMapper.countInboxPendingAck(actor.accountId());

        List<InboxListItemVO> items = rows.stream().map(InboxService::toListItem).toList();
        return new InboxListResponse(page, size, total, unreadCount, pendingAckCount, items);
    }

    public InboxDetailResponse getDetail(AuthenticatedActor actor, UUID deliveryId) {
        InboxItemRow row = noticeRecipientMapper.selectInboxDetail(deliveryId, actor.accountId());
        if (row == null) {
            throw BizException.notFound("消息不存在");
        }
        return toDetail(row);
    }

    @Transactional
    public InboxReceiptResponse markRead(AuthenticatedActor actor, UUID deliveryId) {
        InboxItemRow existing =
                noticeRecipientMapper.selectInboxDetail(deliveryId, actor.accountId());
        if (existing == null) {
            throw BizException.notFound("消息不存在");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        noticeRecipientMapper.markReadFirstTime(deliveryId, actor.accountId(), now);

        Instant effectiveReadAt = existing.getReadAt() != null ? existing.getReadAt() : now;
        return new InboxReceiptResponse(
                existing.getDeliveryId(),
                existing.getNoticeId(),
                Boolean.TRUE.equals(existing.getNeedsAck()),
                formatNullableUtc(effectiveReadAt),
                formatNullableUtc(existing.getAcknowledgedAt()));
    }

    @Transactional
    public InboxReceiptResponse acknowledge(AuthenticatedActor actor, UUID deliveryId) {
        InboxItemRow existing =
                noticeRecipientMapper.selectInboxDetail(deliveryId, actor.accountId());
        if (existing == null) {
            throw BizException.notFound("消息不存在");
        }
        if (!Boolean.TRUE.equals(existing.getNeedsAck())) {
            throw BizException.conflict(ErrorCode.ACK_NOT_REQUIRED, "该通知无需收悉确认");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        noticeRecipientMapper.markAcknowledgedFirstTime(deliveryId, actor.accountId(), now);

        Instant effectiveAckAt =
                existing.getAcknowledgedAt() != null ? existing.getAcknowledgedAt() : now;
        if (existing.getAcknowledgedAt() == null) {
            UUID factSourceId =
                    UUID.nameUUIDFromBytes(
                            (deliveryId + ":" + actor.accountId())
                                    .getBytes(StandardCharsets.UTF_8));
            auditTrailService.recordFact(
                    "NOTICE_ACK",
                    factSourceId,
                    1L,
                    1,
                    "NOTICE_ACKNOWLEDGED",
                    existing.getCampusAtPublish(),
                    actor.accountId(),
                    effectiveAckAt,
                    "PENDING_ACK",
                    "ACKNOWLEDGED",
                    null,
                    "RECIPIENT",
                    writeJson(
                            Map.of(
                                    "noticeId",
                                    existing.getNoticeId().toString(),
                                    "deliveryId",
                                    deliveryId.toString(),
                                    "accountId",
                                    actor.accountId().toString())));
        }

        // Crucially preserve existing readAt without implicitly mutating it
        return new InboxReceiptResponse(
                existing.getDeliveryId(),
                existing.getNoticeId(),
                true,
                formatNullableUtc(existing.getReadAt()),
                formatNullableUtc(effectiveAckAt));
    }

    private static InboxListItemVO toListItem(InboxItemRow row) {
        String body = row.getBody() == null ? "" : row.getBody();
        String preview =
                body.length() <= PREVIEW_MAX_LENGTH
                        ? body
                        : body.substring(0, PREVIEW_MAX_LENGTH) + "...";
        return new InboxListItemVO(
                row.getDeliveryId(),
                row.getNoticeId(),
                row.getNoticeKind(),
                row.getDeliveryKind(),
                row.getSeq(),
                row.getTitle(),
                preview,
                Boolean.TRUE.equals(row.getNeedsAck()),
                formatUtc(row.getPublishedAt()),
                row.getPublishedByName(),
                row.getCampusAtPublish(),
                row.getCampusName(),
                ActorRole.valueOf(row.getRoleAtPublish()),
                formatNullableUtc(row.getReadAt()),
                formatNullableUtc(row.getAcknowledgedAt()));
    }

    private static InboxDetailResponse toDetail(InboxItemRow row) {
        return new InboxDetailResponse(
                row.getDeliveryId(),
                row.getNoticeId(),
                row.getNoticeKind(),
                row.getDeliveryKind(),
                row.getSeq(),
                row.getTitle(),
                row.getBody(),
                Boolean.TRUE.equals(row.getNeedsAck()),
                formatUtc(row.getPublishedAt()),
                row.getPublishedByName(),
                row.getCampusAtPublish(),
                row.getCampusName(),
                ActorRole.valueOf(row.getRoleAtPublish()),
                formatNullableUtc(row.getReadAt()),
                formatNullableUtc(row.getAcknowledgedAt()));
    }

    private static String normalizeStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ALL";
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_INBOX_STATUSES.contains(normalized)) {
            throw BizException.validationError("status 仅支持 ALL、UNREAD、NEEDS_ACK 或 ACKNOWLEDGED");
        }
        return normalized;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize JSON", ex);
        }
    }

    private static String formatUtc(Instant instant) {
        return DateTimeFormatter.ISO_INSTANT.format(instant);
    }

    private static String formatNullableUtc(Instant instant) {
        return instant == null ? null : DateTimeFormatter.ISO_INSTANT.format(instant);
    }
}
