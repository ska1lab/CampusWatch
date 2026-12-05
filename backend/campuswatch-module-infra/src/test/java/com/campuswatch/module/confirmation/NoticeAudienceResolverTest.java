package com.campuswatch.module.confirmation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.module.confirmation.controller.vo.AudiencePreviewVO;
import com.campuswatch.module.confirmation.controller.vo.NoticeDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedNoticeSnapshotVO;
import com.campuswatch.module.confirmation.controller.vo.AudienceRecipientPreviewVO;
import com.campuswatch.module.confirmation.service.NoticeAudienceResolver;
import com.campuswatch.module.confirmation.dal.ActionConfirmationMapper;
import com.campuswatch.module.confirmation.dal.dataobject.ActionConfirmationDO;
import com.campuswatch.module.notice.dal.NoticeMapper;
import com.campuswatch.module.notice.dal.NoticeDeliveryMapper;
import com.campuswatch.module.notice.dal.dataobject.DeliverySummaryRow;
import com.campuswatch.module.notice.dal.dataobject.NoticeDO;
import tools.jackson.databind.ObjectMapper;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.identity.service.RecipientSnapshot;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class NoticeAudienceResolverTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ACC_1 = UUID.fromString("22222222-2222-4222-8222-000000000004");
    private static final UUID ACC_2 = UUID.fromString("22222222-2222-4222-8222-000000000007");

    @Mock
    private IdentityAuthorizationService identityAuthorizationService;

    @Mock
    private CampusDirectoryService campusDirectoryService;

    @Mock private NoticeMapper noticeMapper;
    @Mock private NoticeDeliveryMapper deliveryMapper;
    @Mock private ActionConfirmationMapper confirmationMapper;
    @Mock private ObjectMapper objectMapper;

    private NoticeAudienceResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new NoticeAudienceResolver(identityAuthorizationService, campusDirectoryService,
                noticeMapper, deliveryMapper, confirmationMapper, objectMapper);
    }

    @Test
    void correctionUsesOriginalConfirmedRecipientsWithoutConsultingCurrentDirectory() {
        UUID noticeId = UUID.randomUUID();
        UUID confirmationId = UUID.randomUUID();
        NoticeDraftPayloadVO initial = new NoticeDraftPayloadVO("WARNING", "INITIAL", "原预警", "原文",
                List.of(EAST_ID), List.of(ActorRole.STUDENT_STAFF), true);
        NoticeDraftPayloadVO corrected = new NoticeDraftPayloadVO("WARNING", "CORRECTION", "更正", "东门",
                List.of(EAST_ID), List.of(ActorRole.STUDENT_STAFF), true);
        AudienceRecipientPreviewVO recipient = new AudienceRecipientPreviewVO(ACC_1, "student.east1", "陈晨",
                ActorRole.STUDENT_STAFF, EAST_ID, "EAST", "东校区");
        AudiencePreviewVO original = new AudiencePreviewVO(1, "original-digest", List.of(),
                List.of(ActorRole.STUDENT_STAFF), List.of(recipient));
        NoticeDO notice = new NoticeDO();
        notice.setKind("WARNING");
        DeliverySummaryRow delivery = new DeliverySummaryRow();
        delivery.setKind("INITIAL");
        delivery.setConfirmationId(confirmationId);
        ActionConfirmationDO confirmation = new ActionConfirmationDO();
        confirmation.setReviewedSnapshot("snapshot");
        when(noticeMapper.selectById(noticeId)).thenReturn(notice);
        when(deliveryMapper.selectSummariesByNoticeId(noticeId)).thenReturn(List.of(delivery));
        when(confirmationMapper.selectById(confirmationId)).thenReturn(confirmation);
        when(objectMapper.readValue("snapshot", ReviewedNoticeSnapshotVO.class))
                .thenReturn(new ReviewedNoticeSnapshotVO(initial, original));

        assertThat(resolver.resolvePreview(corrected, noticeId)).isEqualTo(original);
        verifyNoInteractions(identityAuthorizationService, campusDirectoryService);
    }

    @Test
    void normalizeDeduplicatesAndSortsCampusesAndRolesAndDefaultsNeedsAck() {
        NoticeDraftPayloadVO raw =
                new NoticeDraftPayloadVO(
                        " warning ",
                        " initial ",
                        "  东校区暴雨预警  ",
                        "  请远离低洼积水路段  ",
                        List.of(EAST_ID, EAST_ID),
                        List.of(ActorRole.STUDENT_STAFF, ActorRole.RESPONDER, ActorRole.STUDENT_STAFF),
                        null);

        NoticeDraftPayloadVO normalized = resolver.normalizeAndValidatePayload(raw);
        assertThat(normalized.noticeKind()).isEqualTo("WARNING");
        assertThat(normalized.deliveryKind()).isEqualTo("INITIAL");
        assertThat(normalized.title()).isEqualTo("东校区暴雨预警");
        assertThat(normalized.body()).isEqualTo("请远离低洼积水路段");
        assertThat(normalized.campusIds()).containsExactly(EAST_ID);
        assertThat(normalized.targetRoles())
                .containsExactly(ActorRole.RESPONDER, ActorRole.STUDENT_STAFF);
        assertThat(normalized.needsAck()).isTrue();
    }

    @Test
    void resolvePreviewDeduplicatesRecipientsAndChangesDigestWhenAudienceOrDirectoryChanges() {
        NoticeDraftPayloadVO payload =
                resolver.normalizeAndValidatePayload(
                        new NoticeDraftPayloadVO(
                                "WARNING",
                                "INITIAL",
                                "暴雨预警",
                                "正文内容",
                                List.of(EAST_ID),
                                List.of(ActorRole.STUDENT_STAFF, ActorRole.RESPONDER),
                                true));

        CampusSnapshot eastV1 = new CampusSnapshot(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L);
        RecipientSnapshot student1 =
                new RecipientSnapshot(
                        ACC_1, "student.east1", "陈晨", ActorRole.STUDENT_STAFF, EAST_ID);
        RecipientSnapshot responder1 =
                new RecipientSnapshot(
                        ACC_2, "responder.east1", "赵强", ActorRole.RESPONDER, EAST_ID);

        when(campusDirectoryService.findSnapshotsByIds(anySet())).thenReturn(List.of(eastV1));
        // Duplicate student1 intentionally to verify defensive deduplication + sorting by login
        when(identityAuthorizationService.resolveRecipientSnapshots(anySet(), anySet()))
                .thenReturn(List.of(student1, responder1, student1));

        AudiencePreviewVO preview1 = resolver.resolvePreview(payload);
        assertThat(preview1.totalCount()).isEqualTo(2);
        assertThat(preview1.recipients())
                .extracting("login")
                .containsExactly("responder.east1", "student.east1");

        // Directory version bump changes digest
        CampusSnapshot eastV2 = new CampusSnapshot(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 2L);
        when(campusDirectoryService.findSnapshotsByIds(anySet())).thenReturn(List.of(eastV2));
        AudiencePreviewVO preview2 = resolver.resolvePreview(payload);
        assertThat(preview2.audienceDigest()).isNotEqualTo(preview1.audienceDigest());

        // Audience membership change changes digest
        when(campusDirectoryService.findSnapshotsByIds(anySet())).thenReturn(List.of(eastV1));
        when(identityAuthorizationService.resolveRecipientSnapshots(anySet(), anySet()))
                .thenReturn(List.of(student1));
        AudiencePreviewVO preview3 = resolver.resolvePreview(payload);
        assertThat(preview3.totalCount()).isEqualTo(1);
        assertThat(preview3.audienceDigest()).isNotEqualTo(preview1.audienceDigest());
    }

    @Test
    void rejectsUnsupportedDeliveryKind() {
        NoticeDraftPayloadVO bad =
                new NoticeDraftPayloadVO(
                        "WARNING",
                        "UNKNOWN",
                        "标题",
                        "正文",
                        List.of(EAST_ID),
                        List.of(ActorRole.STUDENT_STAFF),
                        true);
        assertThatThrownBy(() -> resolver.normalizeAndValidatePayload(bad))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }
}
