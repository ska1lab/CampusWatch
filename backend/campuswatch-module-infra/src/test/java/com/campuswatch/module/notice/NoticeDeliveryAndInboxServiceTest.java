package com.campuswatch.module.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.ConfirmationExecutionContext;
import com.campuswatch.module.confirmation.service.NoticeAudienceResolver;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.notice.controller.vo.InboxReceiptResponse;
import com.campuswatch.module.notice.controller.vo.PublishNoticeDeliveryRequest;
import com.campuswatch.module.notice.controller.vo.PublishNoticeDeliveryResponse;
import com.campuswatch.module.notice.dal.NoticeDeliveryMapper;
import com.campuswatch.module.notice.dal.NoticeMapper;
import com.campuswatch.module.notice.dal.NoticeRecipientMapper;
import com.campuswatch.module.notice.dal.dataobject.DeliverySummaryRow;
import com.campuswatch.module.notice.dal.dataobject.InboxItemRow;
import com.campuswatch.module.notice.dal.dataobject.NoticeListRow;
import com.campuswatch.module.notice.service.InboxService;
import com.campuswatch.module.notice.service.NoticeDeliveryService;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class NoticeDeliveryAndInboxServiceTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-4222-8222-000000000004");
    private static final UUID NOTICE_ID = UUID.fromString("66666666-6666-4666-8666-000000000001");
    private static final UUID DELIVERY_ID = UUID.fromString("99999999-9999-4999-8999-000000000001");
    private static final UUID DRAFT_ID = UUID.fromString("55555555-5555-4555-8555-000000000001");
    private static final UUID CONF_ID = UUID.fromString("77777777-7777-4777-8777-000000000001");
    private static final UUID RECEIPT_ID = UUID.fromString("88888888-8888-4888-8888-000000000001");

    @Mock
    private NoticeMapper noticeMapper;

    @Mock
    private NoticeDeliveryMapper noticeDeliveryMapper;

    @Mock
    private NoticeRecipientMapper noticeRecipientMapper;

    @Mock
    private ActionDraftService actionDraftService;

    @Mock
    private NoticeAudienceResolver audienceResolver;

    @Mock
    private IdentityAuthorizationService identityAuthorizationService;

    @Mock
    private CommandReceiptService commandReceiptService;

    @Mock
    private AuditTrailService auditTrailService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void markReadAndAcknowledgeUpdateIndependentlyAndPreserveFirstTimestamps() {
        Instant tRead1 = Instant.parse("2026-12-05T08:10:00Z");
        Instant tRead2 = Instant.parse("2026-12-05T08:15:00Z");
        Instant tAck1 = Instant.parse("2026-12-05T08:20:00Z");
        Instant tAck2 = Instant.parse("2026-12-05T08:25:00Z");

        AuthenticatedActor student = studentActor();

        // 1. Opening正文 marks readAt ONLY, leaves acknowledgedAt null
        InboxItemRow unreadRow = sampleInboxRow(true, null, null);
        when(noticeRecipientMapper.selectInboxDetail(DELIVERY_ID, STUDENT_ID)).thenReturn(unreadRow);

        InboxService serviceT1 =
                new InboxService(
                        noticeRecipientMapper,
                        auditTrailService,
                        objectMapper,
                        Clock.fixed(tRead1, ZoneOffset.UTC));
        InboxReceiptResponse readResp1 = serviceT1.markRead(student, DELIVERY_ID);
        assertThat(readResp1.readAt()).isEqualTo("2026-12-05T08:10:00Z");
        assertThat(readResp1.acknowledgedAt()).isNull();
        verify(noticeRecipientMapper).markReadFirstTime(DELIVERY_ID, STUDENT_ID, tRead1);
        verify(noticeRecipientMapper, never()).markAcknowledgedFirstTime(any(), any(), any());

        // 2. Repeated read later preserves first readAt
        InboxItemRow alreadyReadRow = sampleInboxRow(true, tRead1, null);
        when(noticeRecipientMapper.selectInboxDetail(DELIVERY_ID, STUDENT_ID))
                .thenReturn(alreadyReadRow);
        InboxService serviceT2 =
                new InboxService(
                        noticeRecipientMapper,
                        auditTrailService,
                        objectMapper,
                        Clock.fixed(tRead2, ZoneOffset.UTC));
        InboxReceiptResponse readResp2 = serviceT2.markRead(student, DELIVERY_ID);
        assertThat(readResp2.readAt()).isEqualTo("2026-12-05T08:10:00Z");
        assertThat(readResp2.acknowledgedAt()).isNull();

        // 3. Clicking acknowledge updates acknowledgedAt and records audit fact, keeping readAt intact
        InboxService serviceT3 =
                new InboxService(
                        noticeRecipientMapper,
                        auditTrailService,
                        objectMapper,
                        Clock.fixed(tAck1, ZoneOffset.UTC));
        InboxReceiptResponse ackResp1 = serviceT3.acknowledge(student, DELIVERY_ID);
        assertThat(ackResp1.readAt()).isEqualTo("2026-12-05T08:10:00Z");
        assertThat(ackResp1.acknowledgedAt()).isEqualTo("2026-12-05T08:20:00Z");
        verify(noticeRecipientMapper).markAcknowledgedFirstTime(DELIVERY_ID, STUDENT_ID, tAck1);
        verify(auditTrailService)
                .recordFact(
                        eq("NOTICE_ACK"),
                        any(),
                        eq(1L),
                        eq(1),
                        eq("NOTICE_ACKNOWLEDGED"),
                        eq(EAST_ID),
                        eq(STUDENT_ID),
                        eq(tAck1),
                        eq("PENDING_ACK"),
                        eq("ACKNOWLEDGED"),
                        eq(null),
                        eq("RECIPIENT"),
                        anyString());

        // 4. Repeated acknowledge later preserves first acknowledgedAt and does not rewrite fact
        InboxItemRow alreadyAckedRow = sampleInboxRow(true, tRead1, tAck1);
        when(noticeRecipientMapper.selectInboxDetail(DELIVERY_ID, STUDENT_ID))
                .thenReturn(alreadyAckedRow);
        InboxService serviceT4 =
                new InboxService(
                        noticeRecipientMapper,
                        auditTrailService,
                        objectMapper,
                        Clock.fixed(tAck2, ZoneOffset.UTC));
        InboxReceiptResponse ackResp2 = serviceT4.acknowledge(student, DELIVERY_ID);
        assertThat(ackResp2.acknowledgedAt()).isEqualTo("2026-12-05T08:20:00Z");
    }

    @Test
    void acknowledgeOnNoticeWithoutAckRequirementReturns409() {
        InboxItemRow noAckRow = sampleInboxRow(false, null, null);
        when(noticeRecipientMapper.selectInboxDetail(DELIVERY_ID, STUDENT_ID)).thenReturn(noAckRow);

        InboxService service =
                new InboxService(
                        noticeRecipientMapper,
                        auditTrailService,
                        objectMapper,
                        Clock.fixed(Instant.parse("2026-12-05T08:30:00Z"), ZoneOffset.UTC));

        assertThatThrownBy(() -> service.acknowledge(studentActor(), DELIVERY_ID))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.ACK_NOT_REQUIRED);
    }

    @Test
    void responseLossRetryReplaysExistingReceiptWithoutCreatingSecondDelivery() {
        AuthenticatedActor admin = adminActor();
        PublishNoticeDeliveryRequest req = new PublishNoticeDeliveryRequest("INITIAL", CONF_ID, 0L);
        String expectedDigest =
                TokenDigester.sha256Hex(
                        "PUBLISH_DELIVERY:v1|" + NOTICE_ID + "|INITIAL|" + CONF_ID + "|0");

        CommandReceiptRecord committedReceipt =
                new CommandReceiptRecord(
                        RECEIPT_ID,
                        ADMIN_ID,
                        NoticeDeliveryService.OP_PUBLISH_DELIVERY,
                        "idem-lost-response",
                        expectedDigest,
                        CONF_ID,
                        DELIVERY_ID,
                        "{}",
                        Instant.parse("2026-12-05T08:06:00Z"));

        when(actionDraftService.lockConfirmationForExecution(CONF_ID)).thenReturn(Optional.empty());
        when(commandReceiptService.findByActorOperationAndKey(
                        ADMIN_ID, NoticeDeliveryService.OP_PUBLISH_DELIVERY, "idem-lost-response"))
                .thenReturn(Optional.of(committedReceipt));

        DeliverySummaryRow deliveryRow = new DeliverySummaryRow();
        deliveryRow.setDeliveryId(DELIVERY_ID);
        deliveryRow.setNoticeId(NOTICE_ID);
        deliveryRow.setSeq(1);
        deliveryRow.setKind("INITIAL");
        deliveryRow.setTitle("东校区暴雨预警");
        deliveryRow.setBody("正文");
        deliveryRow.setAudienceRule(
                "{\"campusIds\":[\"" + EAST_ID + "\"],\"targetRoles\":[\"STUDENT_STAFF\"]}");
        deliveryRow.setNeedsAck(true);
        deliveryRow.setConfirmationId(CONF_ID);
        deliveryRow.setPublishedBy(ADMIN_ID);
        deliveryRow.setPublishedByName("李华");
        deliveryRow.setPublishedAt(Instant.parse("2026-12-05T08:06:00Z"));
        deliveryRow.setTotalRecipients(2L);
        deliveryRow.setReadCount(0L);
        deliveryRow.setAcknowledgedCount(0L);

        NoticeListRow headerRow = new NoticeListRow();
        headerRow.setNoticeId(NOTICE_ID);
        headerRow.setKind("WARNING");
        headerRow.setTitle("东校区暴雨预警");
        headerRow.setIssuedBy(ADMIN_ID);
        headerRow.setIssuedByName("李华");
        headerRow.setFirstPublishedAt(Instant.parse("2026-12-05T08:06:00Z"));
        headerRow.setVersion(1L);

        when(noticeDeliveryMapper.selectSummaryByDeliveryId(DELIVERY_ID)).thenReturn(deliveryRow);
        when(noticeMapper.selectHeaderById(NOTICE_ID)).thenReturn(headerRow);

        NoticeDeliveryService service = createNoticeDeliveryService();
        PublishNoticeDeliveryResponse response =
                service.publishDelivery(admin, NOTICE_ID, req, "idem-lost-response", "trace-1");

        assertThat(response.replayed()).isTrue();
        assertThat(response.receiptId()).isEqualTo(RECEIPT_ID);
        assertThat(response.delivery().deliveryId()).isEqualTo(DELIVERY_ID);
        verify(noticeMapper, never()).insertNotice(any());
        verify(noticeDeliveryMapper, never()).insertDelivery(any());
        verify(noticeRecipientMapper, never()).insertRecipient(any());
        verify(commandReceiptService, never())
                .recordReceipt(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void audienceDriftBetweenConfirmationAndPublishReturns409AndWritesNothing() {
        AuthenticatedActor admin = adminActor();
        NoticeDraftPayloadVO payload =
                new NoticeDraftPayloadVO(
                        "WARNING",
                        "INITIAL",
                        "东校区暴雨预警",
                        "请绕行",
                        List.of(EAST_ID),
                        List.of(ActorRole.STUDENT_STAFF),
                        true);
        AudiencePreviewVO confirmedAudience =
                new AudiencePreviewVO(
                        2,
                        "digest-at-confirm",
                        List.of(new AudienceCampusSnapshotVO(EAST_ID, "EAST", "东校区", 1L)),
                        List.of(ActorRole.STUDENT_STAFF),
                        List.of());
        AudiencePreviewVO liveDriftedAudience =
                new AudiencePreviewVO(
                        1,
                        "digest-after-change",
                        List.of(new AudienceCampusSnapshotVO(EAST_ID, "EAST", "东校区", 1L)),
                        List.of(ActorRole.STUDENT_STAFF),
                        List.of(
                                new AudienceRecipientPreviewVO(
                                        STUDENT_ID,
                                        "student.east1",
                                        "陈晨",
                                        ActorRole.STUDENT_STAFF,
                                        EAST_ID,
                                        "EAST",
                                        "东校区")));

        ConfirmationExecutionContext ctx =
                new ConfirmationExecutionContext(
                        CONF_ID,
                        ADMIN_ID,
                        NoticeAudienceResolver.ACTION_PUBLISH_NOTICE,
                        NOTICE_ID,
                        0L,
                        DRAFT_ID,
                        1,
                        1,
                        ActionDraftService.STATUS_CONFIRMED,
                        "reviewed-digest",
                        "digest-at-confirm",
                        new ReviewedNoticeSnapshotVO(payload, confirmedAudience),
                        Instant.parse("2026-12-05T08:05:00Z"));

        when(actionDraftService.lockConfirmationForExecution(CONF_ID)).thenReturn(Optional.of(ctx));
        when(commandReceiptService.findByActorOperationAndKey(any(), any(), any()))
                .thenReturn(Optional.empty());
        when(commandReceiptService.findByConfirmationId(CONF_ID)).thenReturn(Optional.empty());
        when(noticeMapper.selectById(NOTICE_ID)).thenReturn(null);
        when(audienceResolver.resolvePreview(payload)).thenReturn(liveDriftedAudience);

        NoticeDeliveryService service = createNoticeDeliveryService();
        PublishNoticeDeliveryRequest req = new PublishNoticeDeliveryRequest("INITIAL", CONF_ID, 0L);

        assertThatThrownBy(() -> service.publishDelivery(admin, NOTICE_ID, req, "idem-drift", "t2"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.STALE_CONFIRMATION);

        verify(noticeMapper, never()).insertNotice(any());
        verify(noticeDeliveryMapper, never()).insertDelivery(any());
        verify(noticeRecipientMapper, never()).insertRecipient(any());
        verify(auditTrailService)
                .recordAttempt(
                        eq("t2"),
                        eq(ADMIN_ID),
                        eq(EAST_ID),
                        eq(NoticeDeliveryService.OP_PUBLISH_DELIVERY),
                        eq(NOTICE_ID),
                        eq(CONF_ID),
                        eq("REJECTED"),
                        eq(ErrorCode.STALE_CONFIRMATION));
        verify(auditTrailService, never())
                .recordFact(
                        any(), any(), anyLong(), anyInt(), any(), any(), any(), any(), any(), any(),
                        any(), any(), any());
    }

    private NoticeDeliveryService createNoticeDeliveryService() {
        return new NoticeDeliveryService(
                noticeMapper,
                noticeDeliveryMapper,
                noticeRecipientMapper,
                actionDraftService,
                audienceResolver,
                identityAuthorizationService,
                commandReceiptService,
                auditTrailService,
                TransactionOperations.withoutTransaction(),
                objectMapper,
                Clock.fixed(Instant.parse("2026-12-05T08:06:00Z"), ZoneOffset.UTC));
    }

    private static AuthenticatedActor adminActor() {
        return new AuthenticatedActor(
                ADMIN_ID,
                "admin.east",
                "李华（东校区值班管理员）",
                ActorRole.DUTY_ADMIN,
                EAST_ID,
                Set.of(EAST_ID),
                UUID.randomUUID(),
                Instant.parse("2026-12-06T00:00:00Z"));
    }

    private static AuthenticatedActor studentActor() {
        return new AuthenticatedActor(
                STUDENT_ID,
                "student.east1",
                "陈晨（东校区学生）",
                ActorRole.STUDENT_STAFF,
                EAST_ID,
                Set.of(),
                UUID.randomUUID(),
                Instant.parse("2026-12-06T00:00:00Z"));
    }

    private static InboxItemRow sampleInboxRow(
            boolean needsAck, Instant readAt, Instant acknowledgedAt) {
        InboxItemRow row = new InboxItemRow();
        row.setDeliveryId(DELIVERY_ID);
        row.setNoticeId(NOTICE_ID);
        row.setNoticeKind("WARNING");
        row.setDeliveryKind("INITIAL");
        row.setSeq(1);
        row.setTitle("东校区暴雨预警");
        row.setBody("请远离低洼积水路段");
        row.setNeedsAck(needsAck);
        row.setPublishedAt(Instant.parse("2026-12-05T08:06:00Z"));
        row.setPublishedByName("李华");
        row.setCampusAtPublish(EAST_ID);
        row.setCampusName("东校区");
        row.setRoleAtPublish("STUDENT_STAFF");
        row.setReadAt(readAt);
        row.setAcknowledgedAt(acknowledgedAt);
        return row;
    }
}
