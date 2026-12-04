package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.testing.ConcurrencyRaceRunner;
import com.campuswatch.framework.common.testing.ConcurrencyRaceRunner.RaceSummary;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end PostgreSQL + Flyway V3 integration tests for S02:
 * - Campus x Role deduplicated audience intersection
 * - Manual draft -> revision -> confirmation (zero formal writes before publish)
 * - Atomic publish transaction (notice, delivery, recipients, audit_fact, command_receipt)
 * - Separate read vs acknowledgement receipts (preserving first timestamps)
 * - Unauthorized campus rejection, audience change after confirmation (STALE_CONFIRMATION),
 *   same Idempotency-Key with different content (409), and concurrent retries on the same confirmation.
 */
@AutoConfigureMockMvc
class NoticeDeliveryIntegrationTest extends AbstractPostgresIntegrationTest {

    private static final String EAST_ID = "11111111-1111-4111-8111-000000000001";
    private static final String WEST_ID = "11111111-1111-4111-8111-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void fullStormWarningPublishAndIndependentReadVsAckReceipts() throws Exception {
        assertFlywayMigrationApplied("3");

        String eastAdminToken = signIn("admin.east");
        String westAdminToken = signIn("admin.west");
        String studentEast1Token = signIn("student.east1");
        String studentEast2Token = signIn("student.east2");
        String studentWest1Token = signIn("student.west1");
        String responderEast1Token = signIn("responder.east1");

        // 1. Draft for EAST x (STUDENT_STAFF, RESPONDER) -> deduplicated intersection of 4 active users
        MvcResult draftResult =
                mockMvc.perform(
                                post("/api/v1/action-drafts")
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "actionType": "PUBLISH_NOTICE",
                                                  "editReason": "暴雨预警初稿",
                                                  "payload": {
                                                    "noticeKind": "WARNING",
                                                    "deliveryKind": "INITIAL",
                                                    "title": "东校区暴雨黄色预警",
                                                    "body": "预计2小时内有强降雨，请注意低洼积水。",
                                                    "campusIds": ["%s", "%s"],
                                                    "targetRoles": ["STUDENT_STAFF", "RESPONDER", "STUDENT_STAFF"],
                                                    "needsAck": true
                                                  }
                                                }
                                                """
                                                        .formatted(EAST_ID, EAST_ID)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("DRAFT"))
                        .andExpect(jsonPath("$.currentRevisionNo").value(1))
                        .andExpect(jsonPath("$.audiencePreview.totalCount").value(4))
                        .andExpect(
                                jsonPath(
                                        "$.audiencePreview.recipients[*].login",
                                        containsInAnyOrder(
                                                "student.east1",
                                                "student.east2",
                                                "responder.east1",
                                                "responder.east2")))
                        .andReturn();

        JsonNode draftJson = objectMapper.readTree(draftResult.getResponse().getContentAsString());
        String draftId = draftJson.path("draftId").asText();
        String noticeId = draftJson.path("targetRef").asText();

        // Zero formal deliveries before publish
        assertNoticeAndDeliveryCount(noticeId, 0, 0);

        // 2. Append revision 2 narrowing to STUDENT_STAFF only (2 active East students; student.disabled excluded)
        MvcResult revResult =
                mockMvc.perform(
                                post("/api/v1/action-drafts/{draftId}/revisions", draftId)
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "expectedRevisionNo": 1,
                                                  "editReason": "仅面向东校区师生发布绕行提醒",
                                                  "payload": {
                                                    "noticeKind": "WARNING",
                                                    "deliveryKind": "INITIAL",
                                                    "title": "东校区暴雨黄色预警（东门积水提醒）",
                                                    "body": "东门地下通道易积水，请师生绕行北门并及时上报现场情况。",
                                                    "campusIds": ["%s"],
                                                    "targetRoles": ["STUDENT_STAFF"],
                                                    "needsAck": true
                                                  }
                                                }
                                                """
                                                        .formatted(EAST_ID)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.currentRevisionNo").value(2))
                        .andExpect(jsonPath("$.revisions", hasSize(2)))
                        .andExpect(jsonPath("$.audiencePreview.totalCount").value(2))
                        .andExpect(
                                jsonPath(
                                        "$.audiencePreview.recipients[*].login",
                                        containsInAnyOrder("student.east1", "student.east2")))
                        .andReturn();
        String rev2AudienceDigest =
                objectMapper
                        .readTree(revResult.getResponse().getContentAsString())
                        .path("audiencePreview")
                        .path("audienceDigest")
                        .asText();

        // 3. Confirm revision 2 -> STILL zero formal notices or deliveries
        MvcResult confirmResult =
                mockMvc.perform(
                                post("/api/v1/action-drafts/{draftId}/confirmations", draftId)
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "revisionNo": 2,
                                                  "expectedTargetVersion": 0,
                                                  "reviewedAudienceDigest": "%s"
                                                }
                                                """
                                                        .formatted(rev2AudienceDigest)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("PENDING"))
                        .andExpect(jsonPath("$.receipt").isEmpty())
                        .andReturn();
        String confirmationId =
                objectMapper
                        .readTree(confirmResult.getResponse().getContentAsString())
                        .path("confirmationId")
                        .asText();

        assertNoticeAndDeliveryCount(noticeId, 0, 0);

        // 4. Publish formally with Idempotency-Key
        String idemKey = "s02-storm-" + UUID.randomUUID();
        MvcResult pubResult =
                mockMvc.perform(
                                post("/api/v1/notices/{noticeId}/deliveries", noticeId)
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .header("Idempotency-Key", idemKey)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "deliveryKind": "INITIAL",
                                                  "confirmationId": "%s",
                                                  "expectedNoticeVersion": 0
                                                }
                                                """
                                                        .formatted(confirmationId)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.replayed").value(false))
                        .andExpect(jsonPath("$.notice.noticeId").value(noticeId))
                        .andExpect(jsonPath("$.delivery.seq").value(1))
                        .andExpect(jsonPath("$.delivery.totalRecipients").value(2))
                        .andExpect(jsonPath("$.delivery.readCount").value(0))
                        .andExpect(jsonPath("$.delivery.acknowledgedCount").value(0))
                        .andReturn();

        JsonNode pubJson = objectMapper.readTree(pubResult.getResponse().getContentAsString());
        String deliveryId = pubJson.path("delivery").path("deliveryId").asText();
        String receiptId = pubJson.path("receiptId").asText();

        assertNoticeAndDeliveryCount(noticeId, 1, 1);

        // 5. Confirmation lookup now returns EXECUTED + stored receipt (response-loss recovery)
        mockMvc.perform(
                        get("/api/v1/confirmations/{confirmationId}", confirmationId)
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXECUTED"))
                .andExpect(jsonPath("$.receipt.receiptId").value(receiptId))
                .andExpect(jsonPath("$.receipt.resultRef").value(deliveryId));

        // 6. West admin cannot see East notice; East admin sees it in list & deliveries
        mockMvc.perform(
                        get("/api/v1/notices/{noticeId}/deliveries", noticeId)
                                .header("Authorization", "Bearer " + westAdminToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        get("/api/v1/notices")
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].noticeId", hasItem(noticeId)));

        // 7. Non-recipients (student.west1 and responder.east1) cannot view inbox detail (404)
        mockMvc.perform(
                        get("/api/v1/inbox/{deliveryId}", deliveryId)
                                .header("Authorization", "Bearer " + studentWest1Token))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/inbox/{deliveryId}", deliveryId)
                                .header("Authorization", "Bearer " + responderEast1Token))
                .andExpect(status().isNotFound());

        // 8. student.east1 views inbox & detail (pure read-only), then marks read ONLY -> ack still null
        mockMvc.perform(get("/api/v1/inbox").header("Authorization", "Bearer " + studentEast1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].deliveryId", hasItem(deliveryId)));

        mockMvc.perform(
                        get("/api/v1/inbox/{deliveryId}", deliveryId)
                                .header("Authorization", "Bearer " + studentEast1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").isEmpty())
                .andExpect(jsonPath("$.acknowledgedAt").isEmpty());

        MvcResult readRes1 =
                mockMvc.perform(
                                put("/api/v1/inbox/{deliveryId}/read", deliveryId)
                                        .header("Authorization", "Bearer " + studentEast1Token))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.readAt").isNotEmpty())
                        .andExpect(jsonPath("$.acknowledgedAt").isEmpty())
                        .andReturn();
        String firstReadAt =
                objectMapper.readTree(readRes1.getResponse().getContentAsString()).path("readAt").asText();

        // Admin verifies per-recipient receipts: 1 read, 0 acknowledged
        mockMvc.perform(
                        get(
                                        "/api/v1/notices/{noticeId}/deliveries/{deliveryId}/recipients",
                                        noticeId,
                                        deliveryId)
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRecipients").value(2))
                .andExpect(jsonPath("$.readCount").value(1))
                .andExpect(jsonPath("$.acknowledgedCount").value(0))
                .andExpect(jsonPath("$.items[0].login").value("student.east1"))
                .andExpect(jsonPath("$.items[0].readAt").value(firstReadAt))
                .andExpect(jsonPath("$.items[0].acknowledgedAt").isEmpty())
                .andExpect(jsonPath("$.items[1].login").value("student.east2"))
                .andExpect(jsonPath("$.items[1].readAt").isEmpty())
                .andExpect(jsonPath("$.items[1].acknowledgedAt").isEmpty());

        // 9. student.east1 clicks acknowledge -> acknowledgedAt set, readAt preserved
        MvcResult ackRes1 =
                mockMvc.perform(
                                put("/api/v1/inbox/{deliveryId}/acknowledgement", deliveryId)
                                        .header("Authorization", "Bearer " + studentEast1Token))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.readAt").value(firstReadAt))
                        .andExpect(jsonPath("$.acknowledgedAt").isNotEmpty())
                        .andReturn();
        String firstAckAt =
                objectMapper
                        .readTree(ackRes1.getResponse().getContentAsString())
                        .path("acknowledgedAt")
                        .asText();

        // Repeated read/ack preserves first timestamps
        mockMvc.perform(
                        put("/api/v1/inbox/{deliveryId}/acknowledgement", deliveryId)
                                .header("Authorization", "Bearer " + studentEast1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acknowledgedAt").value(firstAckAt));

        // student.east2 reads only, does not acknowledge
        mockMvc.perform(
                        put("/api/v1/inbox/{deliveryId}/read", deliveryId)
                                .header("Authorization", "Bearer " + studentEast2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").isNotEmpty())
                .andExpect(jsonPath("$.acknowledgedAt").isEmpty());

        // Admin sees readCount=2, acknowledgedCount=1
        mockMvc.perform(
                        get(
                                        "/api/v1/notices/{noticeId}/deliveries/{deliveryId}/recipients",
                                        noticeId,
                                        deliveryId)
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readCount").value(2))
                .andExpect(jsonPath("$.acknowledgedCount").value(1));
    }

    @Test
    void unauthorizedCampusDraftIsRejectedWith403AndRecordedAsAttempt() throws Exception {
        String eastAdminToken = signIn("admin.east");

        mockMvc.perform(
                        post("/api/v1/action-drafts")
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "actionType": "PUBLISH_NOTICE",
                                          "payload": {
                                            "noticeKind": "WARNING",
                                            "deliveryKind": "INITIAL",
                                            "title": "越权西校区预警",
                                            "body": "东校区管理员不能发西校区",
                                            "campusIds": ["%s"],
                                            "targetRoles": ["STUDENT_STAFF"],
                                            "needsAck": true
                                          }
                                        }
                                        """
                                                .formatted(WEST_ID)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        Integer rejectedAttempts =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM operation_attempt WHERE action = 'CREATE_ACTION_DRAFT' AND outcome = 'REJECTED' AND reason_code = 'FORBIDDEN'",
                        Integer.class);
        assertThat(rejectedAttempts).isGreaterThanOrEqualTo(1);
    }

    @Test
    void audienceChangeAfterConfirmationInvalidatesPublishWith409AndZeroWrites() throws Exception {
        String eastAdminToken = signIn("admin.east");

        DraftAndConfirm dc = createAndConfirmDraft(eastAdminToken, EAST_ID, "名单变更前确认预警");

        try {
            // Mutate recipient eligibility after confirmation and before publish
            jdbcTemplate.update("UPDATE account SET active = FALSE WHERE login = 'student.east2'");

            // GET confirmation dynamically shows STALE + AUDIENCE_CHANGED
            mockMvc.perform(
                            get("/api/v1/confirmations/{confirmationId}", dc.confirmationId())
                                    .header("Authorization", "Bearer " + eastAdminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("STALE"))
                    .andExpect(jsonPath("$.staleReasons", hasItem("AUDIENCE_CHANGED")));

            // Publish attempt is rejected with 409 STALE_CONFIRMATION
            mockMvc.perform(
                            post("/api/v1/notices/{noticeId}/deliveries", dc.noticeId())
                                    .header("Authorization", "Bearer " + eastAdminToken)
                                    .header("Idempotency-Key", "stale-" + UUID.randomUUID())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(
                                            """
                                            {
                                              "deliveryKind": "INITIAL",
                                              "confirmationId": "%s",
                                              "expectedNoticeVersion": 0
                                            }
                                            """
                                                    .formatted(dc.confirmationId())))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STALE_CONFIRMATION"));

            assertNoticeAndDeliveryCount(dc.noticeId(), 0, 0);
        } finally {
            jdbcTemplate.update("UPDATE account SET active = TRUE WHERE login = 'student.east2'");
        }
    }

    @Test
    void sameIdempotencyKeyWithDifferentContentReturns409Conflict() throws Exception {
        String eastAdminToken = signIn("admin.east");

        DraftAndConfirm first = createAndConfirmDraft(eastAdminToken, EAST_ID, "同键测试通知A");
        DraftAndConfirm second = createAndConfirmDraft(eastAdminToken, EAST_ID, "同键测试通知B");

        String sharedKey = "shared-idem-" + UUID.randomUUID();

        // First publish succeeds
        mockMvc.perform(
                        post("/api/v1/notices/{noticeId}/deliveries", first.noticeId())
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .header("Idempotency-Key", sharedKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "deliveryKind": "INITIAL",
                                          "confirmationId": "%s",
                                          "expectedNoticeVersion": 0
                                        }
                                        """
                                                .formatted(first.confirmationId())))
                .andExpect(status().isCreated());

        // Second publish reuses same Idempotency-Key with different noticeId/confirmationId -> 409
        mockMvc.perform(
                        post("/api/v1/notices/{noticeId}/deliveries", second.noticeId())
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .header("Idempotency-Key", sharedKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "deliveryKind": "INITIAL",
                                          "confirmationId": "%s",
                                          "expectedNoticeVersion": 0
                                        }
                                        """
                                                .formatted(second.confirmationId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        assertNoticeAndDeliveryCount(first.noticeId(), 1, 1);
        assertNoticeAndDeliveryCount(second.noticeId(), 0, 0);
    }

    @Test
    void concurrentRetriesWithSameConfirmationProduceExactlyOneDeliveryAndOneReceipt()
            throws Exception {
        String eastAdminToken = signIn("admin.east");
        DraftAndConfirm dc = createAndConfirmDraft(eastAdminToken, EAST_ID, "并发重试暴雨预警");
        String sharedKey = "race-idem-" + UUID.randomUUID();
        String bodyJson =
                """
                {
                  "deliveryKind": "INITIAL",
                  "confirmationId": "%s",
                  "expectedNoticeVersion": 0
                }
                """
                        .formatted(dc.confirmationId());

        RaceSummary<Integer> summary =
                ConcurrencyRaceRunner.runHttpStatusRace(
                        6,
                        idx ->
                                mockMvc.perform(
                                                post(
                                                                "/api/v1/notices/{noticeId}/deliveries",
                                                                dc.noticeId())
                                                        .header(
                                                                "Authorization",
                                                                "Bearer " + eastAdminToken)
                                                        .header("Idempotency-Key", sharedKey)
                                                        .contentType(MediaType.APPLICATION_JSON)
                                                        .content(bodyJson))
                                        .andReturn()
                                        .getResponse()
                                        .getStatus());

        assertThat(summary.errorCount()).isZero();
        assertThat(summary.conflictCount()).isZero();
        assertThat(summary.successCount()).isEqualTo(6);
        long createdCount =
                summary.outcomes().stream().filter(o -> Integer.valueOf(201).equals(o.result())).count();
        long replayedCount =
                summary.outcomes().stream().filter(o -> Integer.valueOf(200).equals(o.result())).count();
        assertThat(createdCount).isEqualTo(1);
        assertThat(replayedCount).isEqualTo(5);

        // Even retrying the exact same confirmation with a fresh Idempotency-Key returns the same receipt
        mockMvc.perform(
                        post("/api/v1/notices/{noticeId}/deliveries", dc.noticeId())
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .header("Idempotency-Key", "second-key-" + UUID.randomUUID())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bodyJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));

        assertNoticeAndDeliveryCount(dc.noticeId(), 1, 1);

        Integer receiptCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM command_receipt WHERE confirmation_id = CAST(? AS uuid)",
                        Integer.class,
                        dc.confirmationId());
        assertThat(receiptCount).isEqualTo(1);
    }

    private record DraftAndConfirm(String draftId, String noticeId, String confirmationId) {}

    private DraftAndConfirm createAndConfirmDraft(String token, String campusId, String title)
            throws Exception {
        MvcResult draftRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "actionType": "PUBLISH_NOTICE",
                                                  "payload": {
                                                    "noticeKind": "WARNING",
                                                    "deliveryKind": "INITIAL",
                                                    "title": "%s",
                                                    "body": "暴雨蓝色预警测试正文内容。",
                                                    "campusIds": ["%s"],
                                                    "targetRoles": ["STUDENT_STAFF"],
                                                    "needsAck": true
                                                  }
                                                }
                                                """
                                                        .formatted(title, campusId)))
                        .andExpect(status().isCreated())
                        .andReturn();
        JsonNode draftJson = objectMapper.readTree(draftRes.getResponse().getContentAsString());
        String draftId = draftJson.path("draftId").asText();
        String noticeId = draftJson.path("targetRef").asText();

        MvcResult confRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts/{draftId}/confirmations", draftId)
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"revisionNo\":1,\"expectedTargetVersion\":0}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        String confId =
                objectMapper
                        .readTree(confRes.getResponse().getContentAsString())
                        .path("confirmationId")
                        .asText();
        return new DraftAndConfirm(draftId, noticeId, confId);
    }

    private void assertNoticeAndDeliveryCount(String noticeId, int expectedNotices, int expectedDeliveries) {
        Integer noticeCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notice WHERE id = CAST(? AS uuid)",
                        Integer.class,
                        noticeId);
        Integer deliveryCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notice_delivery WHERE notice_id = CAST(? AS uuid)",
                        Integer.class,
                        noticeId);
        assertThat(noticeCount).isEqualTo(expectedNotices);
        assertThat(deliveryCount).isEqualTo(expectedDeliveries);
    }

    private String signIn(String login) throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/auth/sessions")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"login\":\""
                                                        + login
                                                        + "\",\"password\":\"campuswatch-demo\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("accessToken")
                .asText();
    }
}
