package com.campuswatch.module.confirmation.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.confirmation.controller.vo.AudienceCampusSnapshotVO;
import com.campuswatch.module.confirmation.controller.vo.AudiencePreviewVO;
import com.campuswatch.module.confirmation.controller.vo.AudienceRecipientPreviewVO;
import com.campuswatch.module.confirmation.controller.vo.NoticeDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedNoticeSnapshotVO;
import com.campuswatch.module.confirmation.dal.ActionConfirmationMapper;
import com.campuswatch.module.confirmation.dal.dataobject.ActionConfirmationDO;
import com.campuswatch.module.notice.dal.NoticeDeliveryMapper;
import com.campuswatch.module.notice.dal.NoticeMapper;
import com.campuswatch.module.notice.dal.dataobject.DeliverySummaryRow;
import com.campuswatch.module.notice.dal.dataobject.NoticeDO;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.identity.service.RecipientSnapshot;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Normalizes notice draft payloads, resolves deduplicated active intersection recipients, and
 * computes deterministic content and audience SHA-256 digests.
 */
@Component
public class NoticeAudienceResolver {

    public static final String ACTION_PUBLISH_NOTICE = "PUBLISH_NOTICE";
    public static final String DELIVERY_INITIAL = "INITIAL";
    public static final Set<String> VALID_NOTICE_KINDS = Set.of("WARNING", "GENERAL");

    private final IdentityAuthorizationService identityAuthorizationService;
    private final CampusDirectoryService campusDirectoryService;
    private final NoticeMapper noticeMapper;
    private final NoticeDeliveryMapper deliveryMapper;
    private final ActionConfirmationMapper confirmationMapper;
    private final ObjectMapper objectMapper;

    public NoticeAudienceResolver(
            IdentityAuthorizationService identityAuthorizationService,
            CampusDirectoryService campusDirectoryService,
            NoticeMapper noticeMapper,
            NoticeDeliveryMapper deliveryMapper,
            ActionConfirmationMapper confirmationMapper,
            ObjectMapper objectMapper) {
        this.identityAuthorizationService = identityAuthorizationService;
        this.campusDirectoryService = campusDirectoryService;
        this.noticeMapper = noticeMapper;
        this.deliveryMapper = deliveryMapper;
        this.confirmationMapper = confirmationMapper;
        this.objectMapper = objectMapper;
    }

    public NoticeDraftPayloadVO normalizeAndValidatePayload(NoticeDraftPayloadVO raw) {
        if (raw == null) {
            throw BizException.validationError("payload 不能为空");
        }
        String noticeKind = normalizeUpper(raw.noticeKind());
        if (!VALID_NOTICE_KINDS.contains(noticeKind)) {
            throw BizException.validationError("noticeKind 仅支持 WARNING 或 GENERAL");
        }
        String deliveryKind = normalizeUpper(raw.deliveryKind());
        if (!Set.of(DELIVERY_INITIAL, "CORRECTION", "RETRACTION").contains(deliveryKind)) {
            throw BizException.validationError("投递类型仅支持 INITIAL、CORRECTION 或 RETRACTION");
        }
        String title = raw.title() == null ? "" : raw.title().trim();
        if (title.isEmpty() || title.length() > 200) {
            throw BizException.validationError("标题长度必须为 1–200 字符");
        }
        String body = raw.body() == null ? "" : raw.body().trim();
        if (body.isEmpty() || body.length() > 4000) {
            throw BizException.validationError("正文长度必须为 1–4000 字符");
        }
        if (raw.campusIds() == null
                || raw.campusIds().isEmpty()
                || raw.campusIds().stream().anyMatch(Objects::isNull)) {
            throw BizException.validationError("请至少选择一个有效的目标校区");
        }
        if (raw.targetRoles() == null
                || raw.targetRoles().isEmpty()
                || raw.targetRoles().stream().anyMatch(Objects::isNull)) {
            throw BizException.validationError("请至少选择一个有效的目标角色");
        }

        List<UUID> sortedCampuses =
                raw.campusIds().stream()
                        .distinct()
                        .sorted(Comparator.comparing(UUID::toString))
                        .toList();
        List<ActorRole> sortedRoles =
                raw.targetRoles().stream()
                        .distinct()
                        .sorted(Comparator.comparing(Enum::name))
                        .toList();
        boolean needsAck = raw.needsAck() == null || raw.needsAck();

        return new NoticeDraftPayloadVO(
                noticeKind, deliveryKind, title, body, sortedCampuses, sortedRoles, needsAck);
    }

    public List<CampusSnapshot> requireExistingCampuses(List<UUID> campusIds) {
        Set<UUID> requested = new LinkedHashSet<>(campusIds);
        List<CampusSnapshot> found = campusDirectoryService.findSnapshotsByIds(requested);
        if (found.size() != requested.size()) {
            throw BizException.validationError("所选目标校区包含无效或不存在的校区 ID");
        }
        return found.stream()
                .sorted(
                        Comparator.comparing(CampusSnapshot::code)
                                .thenComparing(c -> c.id().toString()))
                .toList();
    }

    public AudiencePreviewVO resolvePreview(NoticeDraftPayloadVO normalizedPayload) {
        List<CampusSnapshot> campuses = requireExistingCampuses(normalizedPayload.campusIds());
        Map<UUID, CampusSnapshot> campusMap =
                campuses.stream().collect(Collectors.toMap(CampusSnapshot::id, c -> c));

        Set<UUID> campusIdSet = new LinkedHashSet<>(normalizedPayload.campusIds());
        Set<ActorRole> roleSet = new LinkedHashSet<>(normalizedPayload.targetRoles());
        List<RecipientSnapshot> rawRecipients =
                identityAuthorizationService.resolveRecipientSnapshots(campusIdSet, roleSet);

        // Defensively deduplicate by accountId and guarantee deterministic ordering
        Map<UUID, AudienceRecipientPreviewVO> deduped = new LinkedHashMap<>();
        rawRecipients.stream()
                .sorted(
                        Comparator.comparing(RecipientSnapshot::login)
                                .thenComparing(r -> r.accountId().toString()))
                .forEach(
                        r -> {
                            CampusSnapshot campus = campusMap.get(r.homeCampusId());
                            deduped.putIfAbsent(
                                    r.accountId(),
                                    new AudienceRecipientPreviewVO(
                                            r.accountId(),
                                            r.login(),
                                            r.displayName(),
                                            r.role(),
                                            r.homeCampusId(),
                                            campus != null ? campus.code() : "",
                                            campus != null ? campus.name() : ""));
                        });

        List<AudienceRecipientPreviewVO> recipients = List.copyOf(deduped.values());
        List<AudienceCampusSnapshotVO> campusSnapshots =
                campuses.stream()
                        .map(
                                c ->
                                        new AudienceCampusSnapshotVO(
                                                c.id(), c.code(), c.name(), c.directoryVersion()))
                        .toList();

        String audienceDigest =
                computeAudienceDigest(
                        campusSnapshots, normalizedPayload.targetRoles(), recipients);
        return new AudiencePreviewVO(
                recipients.size(),
                audienceDigest,
                campusSnapshots,
                normalizedPayload.targetRoles(),
                recipients);
    }

    public AudiencePreviewVO resolvePreview(NoticeDraftPayloadVO payload, UUID targetRef) {
        return resolvePreview(payload, targetRef, null);
    }

    public AudiencePreviewVO resolvePreview(
            NoticeDraftPayloadVO payload, UUID targetRef, AuthenticatedActor actor) {
        if (DELIVERY_INITIAL.equals(payload.deliveryKind())) {
            return resolvePreview(payload);
        }
        if (targetRef == null) {
            throw BizException.validationError("更正或撤回必须指定原通知");
        }
        NoticeDO notice = noticeMapper.selectById(targetRef);
        List<DeliverySummaryRow> deliveries = deliveryMapper.selectSummariesByNoticeId(targetRef);
        DeliverySummaryRow initial = deliveries.stream().filter(d -> DELIVERY_INITIAL.equals(d.getKind()))
                .findFirst().orElseThrow(() -> BizException.notFound("原通知不存在"));
        ActionConfirmationDO confirmation = confirmationMapper.selectById(initial.getConfirmationId());
        if (notice == null || confirmation == null) {
            throw BizException.notFound("原通知不存在");
        }
        ReviewedNoticeSnapshotVO snapshot = objectMapper.readValue(
                confirmation.getReviewedSnapshot(), ReviewedNoticeSnapshotVO.class);
        if (actor != null && snapshot.payload().campusIds().stream().anyMatch(id -> !actor.hasCampusGrant(id))) {
            throw BizException.notFound("原通知不存在或不在当前管理校区范围内");
        }
        if (!notice.getKind().equals(payload.noticeKind())
                || !snapshot.payload().campusIds().equals(payload.campusIds())
                || !snapshot.payload().targetRoles().equals(payload.targetRoles())) {
            throw BizException.validationError("更正或撤回必须沿用原通知类型、校区和角色范围");
        }
        return snapshot.audience();
    }

    public void requireTargetVersion(NoticeDraftPayloadVO payload, UUID targetRef, long version) {
        if (DELIVERY_INITIAL.equals(payload.deliveryKind())) {
            if (version != 0) {
                throw BizException.validationError("初始通知发布的 expectedTargetVersion 必须为 0");
            }
            return;
        }
        NoticeDO notice = noticeMapper.selectById(targetRef);
        List<DeliverySummaryRow> deliveries = deliveryMapper.selectSummariesByNoticeId(targetRef);
        if (notice == null || deliveries.isEmpty()) {
            throw BizException.notFound("原通知不存在");
        }
        if (notice.getVersion() != version || "RETRACTION".equals(deliveries.get(0).getKind())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "通知版本已变化或已撤回");
        }
    }

    public String computeAudienceDigest(
            List<AudienceCampusSnapshotVO> campuses,
            List<ActorRole> targetRoles,
            List<AudienceRecipientPreviewVO> recipients) {
        StringBuilder sb = new StringBuilder("AUDIENCE:v1|");
        sb.append("campuses=");
        for (AudienceCampusSnapshotVO c : campuses) {
            sb.append(c.id()).append(':').append(c.directoryVersion()).append(',');
        }
        sb.append("|roles=");
        for (ActorRole role : targetRoles) {
            sb.append(role.name()).append(',');
        }
        sb.append("|recipients=");
        for (AudienceRecipientPreviewVO r : recipients) {
            sb.append(r.accountId())
                    .append(':')
                    .append(r.campusId())
                    .append(':')
                    .append(r.role().name())
                    .append(',');
        }
        return TokenDigester.sha256Hex(sb.toString());
    }

    public String computeReviewedDigest(
            String actionType,
            UUID targetRef,
            long expectedTargetVersion,
            NoticeDraftPayloadVO payload,
            String audienceDigest) {
        String canonical =
                "REVIEW:v1|"
                        + actionType
                        + "|"
                        + targetRef
                        + "|"
                        + expectedTargetVersion
                        + "|"
                        + payload.noticeKind()
                        + "|"
                        + payload.deliveryKind()
                        + "|"
                        + payload.title()
                        + "|"
                        + payload.body()
                        + "|"
                        + Boolean.TRUE.equals(payload.needsAck())
                        + "|"
                        + payload.campusIds().stream()
                                .map(UUID::toString)
                                .collect(Collectors.joining(","))
                        + "|"
                        + payload.targetRoles().stream()
                                .map(Enum::name)
                                .collect(Collectors.joining(","))
                        + "|"
                        + audienceDigest;
        return TokenDigester.sha256Hex(canonical);
    }

    private static String normalizeUpper(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }
}
