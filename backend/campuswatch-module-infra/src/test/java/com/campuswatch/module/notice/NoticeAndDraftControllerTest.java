package com.campuswatch.module.notice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.config.WebFrameworkAutoConfiguration;
import com.campuswatch.framework.web.security.SessionAuthenticator;
import com.campuswatch.module.confirmation.controller.ActionDraftController;
import com.campuswatch.module.confirmation.controller.ConfirmationController;
import com.campuswatch.module.confirmation.controller.vo.ActionConfirmationResponse;
import com.campuswatch.module.confirmation.controller.vo.ActionDraftResponse;
import com.campuswatch.module.confirmation.controller.vo.AudiencePreviewVO;
import com.campuswatch.module.confirmation.controller.vo.NoticeDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedNoticeSnapshotVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.ActionDraftService.ConfirmationCreationResult;
import com.campuswatch.module.confirmation.service.ActionDraftService.DraftCreationResult;
import com.campuswatch.module.notice.controller.InboxController;
import com.campuswatch.module.notice.controller.NoticeController;
import com.campuswatch.module.notice.controller.vo.InboxListResponse;
import com.campuswatch.module.notice.controller.vo.InboxReceiptResponse;
import com.campuswatch.module.notice.controller.vo.NoticeDeliveryVO;
import com.campuswatch.module.notice.controller.vo.NoticeHeaderVO;
import com.campuswatch.module.notice.controller.vo.NoticeListResponse;
import com.campuswatch.module.notice.controller.vo.PublishNoticeDeliveryResponse;
import com.campuswatch.module.notice.service.InboxService;
import com.campuswatch.module.notice.service.NoticeDeliveryService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({
    ActionDraftController.class,
    ConfirmationController.class,
    NoticeController.class,
    InboxController.class
})
@Import(WebFrameworkAutoConfiguration.class)
class NoticeAndDraftControllerTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-4222-8222-000000000004");
    private static final UUID DRAFT_ID = UUID.fromString("55555555-5555-4555-8555-000000000001");
    private static final UUID NOTICE_ID = UUID.fromString("66666666-6666-4666-8666-000000000001");
    private static final UUID CONF_ID = UUID.fromString("77777777-7777-4777-8777-000000000001");
    private static final UUID RECEIPT_ID = UUID.fromString("88888888-8888-4888-8888-000000000001");
    private static final UUID DELIVERY_ID = UUID.fromString("99999999-9999-4999-8999-000000000001");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SessionAuthenticator sessionAuthenticator;

    @MockitoBean
    private ActionDraftService actionDraftService;

    @MockitoBean
    private NoticeDeliveryService noticeDeliveryService;

    @MockitoBean
    private InboxService inboxService;

    @Test
    void draftConfirmAndPublishFlowReturnsContractStatusCodesAndHeaders() throws Exception {
        AuthenticatedActor admin = adminActor();
        when(sessionAuthenticator.authenticate("cw_admin")).thenReturn(Optional.of(admin));

        NoticeDraftPayloadVO payload =
                new NoticeDraftPayloadVO(
                        "WARNING",
                        "INITIAL",
                        "东校区暴雨预警",
                        "请远离积水区域",
                        List.of(EAST_ID),
                        List.of(ActorRole.STUDENT_STAFF),
                        true);
        AudiencePreviewVO preview =
                new AudiencePreviewVO(2, "aud-digest", List.of(), List.of(ActorRole.STUDENT_STAFF), List.of());
        ActionDraftResponse draftResponse =
                new ActionDraftResponse(
                        DRAFT_ID,
                        "MANUAL",
                        "PUBLISH_NOTICE",
                        NOTICE_ID,
                        "DRAFT",
                        1,
                        ADMIN_ID,
                        "2026-12-05T08:00:00Z",
                        "2026-12-05T08:00:00Z",
                        payload,
                        List.of(),
                        preview,
                        null);
        when(actionDraftService.createDraft(eq(admin), any(), eq("draft-key-1"), any()))
                .thenReturn(new DraftCreationResult(draftResponse, false));

        mockMvc.perform(
                        post("/api/v1/action-drafts")
                                .header("Authorization", "Bearer cw_admin")
                                .header("Idempotency-Key", "draft-key-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "actionType": "PUBLISH_NOTICE",
                                          "payload": {
                                            "noticeKind": "WARNING",
                                            "deliveryKind": "INITIAL",
                                            "title": "东校区暴雨预警",
                                            "body": "请远离积水区域",
                                            "campusIds": ["11111111-1111-4111-8111-000000000001"],
                                            "targetRoles": ["STUDENT_STAFF"],
                                            "needsAck": true
                                          }
                                        }
                                        """))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.draftId").value(DRAFT_ID.toString()))
                .andExpect(jsonPath("$.targetRef").value(NOTICE_ID.toString()));

        ActionConfirmationResponse confResponse =
                new ActionConfirmationResponse(
                        CONF_ID,
                        ADMIN_ID,
                        "PUBLISH_NOTICE",
                        NOTICE_ID,
                        0L,
                        DRAFT_ID,
                        1,
                        "rev-digest",
                        "aud-digest",
                        "2026-12-05T08:05:00Z",
                        "PENDING",
                        List.of(),
                        new ReviewedNoticeSnapshotVO(payload, preview),
                        null);
        when(actionDraftService.confirmDraft(eq(admin), eq(DRAFT_ID), any(), any(), any()))
                .thenReturn(new ConfirmationCreationResult(confResponse, false));

        mockMvc.perform(
                        post("/api/v1/action-drafts/{draftId}/confirmations", DRAFT_ID)
                                .header("Authorization", "Bearer cw_admin")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"revisionNo\":1,\"expectedTargetVersion\":0}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.confirmationId").value(CONF_ID.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"));

        PublishNoticeDeliveryResponse publishResponse =
                new PublishNoticeDeliveryResponse(
                        false,
                        RECEIPT_ID,
                        new NoticeHeaderVO(
                                NOTICE_ID, "WARNING", "东校区暴雨预警", ADMIN_ID, "李华", "2026-12-05T08:06:00Z", 1L),
                        new NoticeDeliveryVO(
                                DELIVERY_ID,
                                NOTICE_ID,
                                1,
                                "INITIAL",
                                null,
                                "东校区暴雨预警",
                                "请远离积水区域",
                                true,
                                CONF_ID,
                                ADMIN_ID,
                                "李华",
                                "2026-12-05T08:06:00Z",
                                List.of(EAST_ID),
                                List.of(ActorRole.STUDENT_STAFF),
                                2L,
                                0L,
                                0L));
        when(noticeDeliveryService.publishDelivery(eq(admin), eq(NOTICE_ID), any(), eq("pub-key-1"), any()))
                .thenReturn(publishResponse);

        mockMvc.perform(
                        post("/api/v1/notices/{noticeId}/deliveries", NOTICE_ID)
                                .header("Authorization", "Bearer cw_admin")
                                .header("Idempotency-Key", "pub-key-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"deliveryKind\":\"INITIAL\",\"confirmationId\":\""
                                                + CONF_ID
                                                + "\",\"expectedNoticeVersion\":0}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.receiptId").value(RECEIPT_ID.toString()))
                .andExpect(jsonPath("$.delivery.deliveryId").value(DELIVERY_ID.toString()));
    }

    @Test
    void inboxReadAndAcknowledgeEndpointsReturnIndependentReceiptsAndEnforceErrors() throws Exception {
        AuthenticatedActor student = studentActor();
        when(sessionAuthenticator.authenticate("cw_student")).thenReturn(Optional.of(student));
        when(inboxService.listInbox(eq(student), eq("ALL"), anyInt(), anyInt()))
                .thenReturn(new InboxListResponse(1, 20, 0L, 0L, 0L, List.of()));
        when(inboxService.markRead(student, DELIVERY_ID))
                .thenReturn(
                        new InboxReceiptResponse(
                                DELIVERY_ID, NOTICE_ID, true, "2026-12-05T08:10:00Z", null));
        when(inboxService.acknowledge(student, DELIVERY_ID))
                .thenReturn(
                        new InboxReceiptResponse(
                                DELIVERY_ID,
                                NOTICE_ID,
                                true,
                                "2026-12-05T08:10:00Z",
                                "2026-12-05T08:12:00Z"));
        when(noticeDeliveryService.listNotices(eq(student), any(), any(), anyInt(), anyInt()))
                .thenThrow(BizException.forbidden("当前账号角色无权执行此操作"));

        mockMvc.perform(get("/api/v1/inbox").header("Authorization", "Bearer cw_student"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));

        mockMvc.perform(
                        put("/api/v1/inbox/{deliveryId}/read", DELIVERY_ID)
                                .header("Authorization", "Bearer cw_student"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").value("2026-12-05T08:10:00Z"))
                .andExpect(jsonPath("$.acknowledgedAt").doesNotExist());

        mockMvc.perform(
                        put("/api/v1/inbox/{deliveryId}/acknowledgement", DELIVERY_ID)
                                .header("Authorization", "Bearer cw_student"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acknowledgedAt").value("2026-12-05T08:12:00Z"));

        mockMvc.perform(get("/api/v1/notices").header("Authorization", "Bearer cw_student"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.FORBIDDEN));

        // Unauthenticated request returns 401
        mockMvc.perform(get("/api/v1/inbox"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHENTICATED));
    }

    @Test
    void noticeListReturnsPaginatedNoticesForAdmin() throws Exception {
        AuthenticatedActor admin = adminActor();
        when(sessionAuthenticator.authenticate("cw_admin")).thenReturn(Optional.of(admin));
        when(noticeDeliveryService.listNotices(eq(admin), eq(null), eq(null), eq(1), eq(20)))
                .thenReturn(new NoticeListResponse(1, 20, 0L, List.of()));

        mockMvc.perform(get("/api/v1/notices").header("Authorization", "Bearer cw_admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.total").value(0));
    }

    private static AuthenticatedActor adminActor() {
        return new AuthenticatedActor(
                ADMIN_ID,
                "admin.east",
                "李华",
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
                "陈晨",
                ActorRole.STUDENT_STAFF,
                EAST_ID,
                Set.of(),
                UUID.randomUUID(),
                Instant.parse("2026-12-06T00:00:00Z"));
    }
}
