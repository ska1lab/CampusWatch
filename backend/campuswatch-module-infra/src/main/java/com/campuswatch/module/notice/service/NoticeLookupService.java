package com.campuswatch.module.notice.service;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.notice.dal.NoticeDeliveryMapper;
import com.campuswatch.module.notice.dal.NoticeMapper;
import com.campuswatch.module.notice.dal.NoticeRecipientMapper;
import com.campuswatch.module.notice.dal.dataobject.DeliverySummaryRow;
import com.campuswatch.module.notice.dal.dataobject.InboxItemRow;
import com.campuswatch.module.notice.dal.dataobject.NoticeListRow;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Read-only application service exposing recipient delivery ownership and warning notice visibility
 * to downstream domains (e.g. incident reporting and primary-warning verification).
 */
@Service
public class NoticeLookupService {

    public record ReceivedDeliverySnapshot(
            UUID deliveryId, UUID noticeId, String noticeKind, String title) {}

    public record AdminNoticeSnapshot(UUID noticeId, String kind, String title) {}

    private final NoticeMapper noticeMapper;
    private final NoticeDeliveryMapper noticeDeliveryMapper;
    private final NoticeRecipientMapper noticeRecipientMapper;
    private final ObjectMapper objectMapper;

    public NoticeLookupService(
            NoticeMapper noticeMapper,
            NoticeDeliveryMapper noticeDeliveryMapper,
            NoticeRecipientMapper noticeRecipientMapper,
            ObjectMapper objectMapper) {
        this.noticeMapper = noticeMapper;
        this.noticeDeliveryMapper = noticeDeliveryMapper;
        this.noticeRecipientMapper = noticeRecipientMapper;
        this.objectMapper = objectMapper;
    }

    public Optional<ReceivedDeliverySnapshot> findReceivedDelivery(
            UUID deliveryId, UUID accountId) {
        if (deliveryId == null || accountId == null) {
            return Optional.empty();
        }
        InboxItemRow row = noticeRecipientMapper.selectInboxDetail(deliveryId, accountId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(
                new ReceivedDeliverySnapshot(
                        row.getDeliveryId(),
                        row.getNoticeId(),
                        row.getNoticeKind(),
                        row.getTitle()));
    }

    public Optional<ReceivedDeliverySnapshot> findDeliveryById(UUID deliveryId) {
        if (deliveryId == null) {
            return Optional.empty();
        }
        DeliverySummaryRow row = noticeDeliveryMapper.selectSummaryByDeliveryId(deliveryId);
        if (row == null) {
            return Optional.empty();
        }
        NoticeListRow notice = noticeMapper.selectHeaderById(row.getNoticeId());
        if (notice == null) {
            return Optional.empty();
        }
        return Optional.of(
                new ReceivedDeliverySnapshot(
                        row.getDeliveryId(), row.getNoticeId(), notice.getKind(), row.getTitle()));
    }

    public Optional<AdminNoticeSnapshot> findVisibleNoticeForAdmin(
            AuthenticatedActor actor, UUID noticeId) {
        if (actor == null || !actor.isDutyAdmin() || noticeId == null) {
            return Optional.empty();
        }
        NoticeListRow header = noticeMapper.selectHeaderById(noticeId);
        if (header == null) {
            return Optional.empty();
        }
        List<DeliverySummaryRow> deliveries =
                noticeDeliveryMapper.selectSummariesByNoticeId(noticeId);
        for (DeliverySummaryRow delivery : deliveries) {
            if (hasCampusOverlap(actor, delivery.getAudienceRule())) {
                return Optional.of(
                        new AdminNoticeSnapshot(
                                header.getNoticeId(), header.getKind(), header.getTitle()));
            }
        }
        return Optional.empty();
    }

    private boolean hasCampusOverlap(AuthenticatedActor actor, String audienceRuleJson) {
        if (audienceRuleJson == null || audienceRuleJson.isBlank()) {
            return false;
        }
        try {
            JsonNode root = objectMapper.readTree(audienceRuleJson);
            JsonNode campuses = root.path("campusIds");
            if (!campuses.isArray()) {
                return false;
            }
            for (JsonNode child : campuses) {
                UUID campusId = UUID.fromString(child.asText());
                if (actor.hasCampusGrant(campusId)) {
                    return true;
                }
            }
            return false;
        } catch (Exception ex) {
            return false;
        }
    }
}
