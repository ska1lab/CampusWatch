package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.testing.ConcurrencyRaceRunner;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class CorrectionsIntegrationTest extends AbstractPostgresIntegrationTest {
    private static final String EAST = "11111111-1111-4111-8111-000000000001";
    private static final String WEST = "11111111-1111-4111-8111-000000000002";
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    @Test
    void correctionCopiesOriginalRecipientsAndReceiptsRemainIndependent() throws Exception {
        String admin = signIn("admin.all");
        String westAdmin = signIn("admin.west");
        String student = signIn("student.east1");
        NoticeFixture initial = publishInitial(admin);
        mvc.perform(put("/api/v1/inbox/{id}/read", initial.deliveryId()).header("Authorization", "Bearer " + student))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/inbox/{id}/acknowledgement", initial.deliveryId()).header("Authorization", "Bearer " + student))
                .andExpect(status().isOk());
        JsonNode oldBefore = getJson("/api/v1/inbox/" + initial.deliveryId(), student, 200);

        jdbcTemplate.update("UPDATE account SET active = false WHERE login = ?", "student.east2");
        try {
            String payload = noticePayload("CORRECTION", "原文西门有误，应为东门。");
            postJson("/api/v1/action-drafts", westAdmin,
                    "{\"actionType\":\"PUBLISH_NOTICE\",\"targetRef\":\"%s\",\"payload\":%s}".formatted(initial.noticeId(), payload), null, 403);
            postJson("/api/v1/action-drafts", westAdmin,
                    "{\"actionType\":\"PUBLISH_NOTICE\",\"targetRef\":\"%s\",\"payload\":%s}"
                            .formatted(initial.noticeId(), payload.replace(EAST, WEST)), null, 404);
            JsonNode correctionDraft = postJson("/api/v1/action-drafts", admin,
                    "{\"actionType\":\"PUBLISH_NOTICE\",\"targetRef\":\"%s\",\"payload\":%s}".formatted(initial.noticeId(), payload), null, 201);
            assertThat(correctionDraft.path("audiencePreview").path("totalCount").asInt()).isEqualTo(initial.recipientCount());
            JsonNode confirmation = confirm(admin, correctionDraft, 1);
            String key = UUID.randomUUID().toString();
            String body = "{\"deliveryKind\":\"CORRECTION\",\"confirmationId\":\"%s\",\"expectedNoticeVersion\":1}".formatted(confirmation.path("confirmationId").asText());
            JsonNode published = postJson("/api/v1/notices/" + initial.noticeId() + "/deliveries", admin, body, key, 201);
            String correctedId = published.path("delivery").path("deliveryId").asText();
            assertThat(published.path("delivery").path("parentDeliveryId").asText()).isEqualTo(initial.deliveryId());
            assertThat(published.path("delivery").path("totalRecipients").asInt()).isEqualTo(initial.recipientCount());
            assertThat(postJson("/api/v1/notices/" + initial.noticeId() + "/deliveries", admin, body, key, 200).path("delivery").path("deliveryId").asText()).isEqualTo(correctedId);
            postJson("/api/v1/notices/" + initial.noticeId() + "/deliveries", admin,
                    body.replace("CORRECTION", "RETRACTION"), key, 409);
            JsonNode newInbox = getJson("/api/v1/inbox/" + correctedId, student, 200);
            assertThat(newInbox.path("deliveryKind").asText()).isEqualTo("CORRECTION");
            assertThat(newInbox.path("readAt").isNull()).isTrue();
            assertThat(newInbox.path("acknowledgedAt").isNull()).isTrue();
            mvc.perform(put("/api/v1/inbox/{id}/acknowledgement", correctedId).header("Authorization", "Bearer " + student)).andExpect(status().isOk());
            JsonNode oldAfter = getJson("/api/v1/inbox/" + initial.deliveryId(), student, 200);
            assertThat(oldAfter.path("readAt").asText()).isEqualTo(oldBefore.path("readAt").asText());
            assertThat(oldAfter.path("acknowledgedAt").asText()).isEqualTo(oldBefore.path("acknowledgedAt").asText());

            JsonNode retractDraft = postJson("/api/v1/action-drafts", admin,
                    "{\"actionType\":\"PUBLISH_NOTICE\",\"targetRef\":\"%s\",\"payload\":%s}".formatted(initial.noticeId(), noticePayload("RETRACTION", "原预警撤回，请以最新消息为准。")), null, 201);
            JsonNode retractConfirmation = confirm(admin, retractDraft, 2);
            JsonNode retracted = postJson("/api/v1/notices/" + initial.noticeId() + "/deliveries", admin,
                    "{\"deliveryKind\":\"RETRACTION\",\"confirmationId\":\"%s\",\"expectedNoticeVersion\":2}".formatted(retractConfirmation.path("confirmationId").asText()), UUID.randomUUID().toString(), 201);
            assertThat(retracted.path("delivery").path("parentDeliveryId").asText()).isEqualTo(correctedId);
            assertThat(retracted.path("delivery").path("totalRecipients").asInt()).isEqualTo(initial.recipientCount());
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notice_delivery WHERE notice_id = ?::uuid", Integer.class, initial.noticeId())).isEqualTo(3);
        } finally {
            jdbcTemplate.update("UPDATE account SET active = true WHERE login = ?", "student.east2");
        }
    }

    @Test
    void crossCampusCorrectionRetainsHistoryAndOriginalTaskAndReplaysConcurrently() throws Exception {
        String all = signIn("admin.all");
        String east = signIn("admin.east");
        String student = signIn("student.east1");
        String westStudent = signIn("student.west1");
        NoticeFixture fixture = publishInitial(all);
        JsonNode report = createReport(student, EAST);
        JsonNode westReport = createReport(westStudent, WEST);
        String reportId = report.path("reportId").asText();
        String oldIncident = accept(all, reportId).path("incident").path("incidentId").asText();
        String target = accept(all, westReport.path("reportId").asText()).path("incident").path("incidentId").asText();
        UUID requirement = UUID.randomUUID();
        UUID task = UUID.randomUUID();
        UUID feedback = UUID.randomUUID();
        UUID responder = jdbcTemplate.queryForObject("SELECT id FROM account WHERE login = ?", UUID.class, "responder.east1");
        UUID adminId = jdbcTemplate.queryForObject("SELECT id FROM account WHERE login = ?", UUID.class, "admin.all");
        jdbcTemplate.update("INSERT INTO incident_requirement(id, incident_id, description, required, created_at) VALUES (?, ?::uuid, '现场处置', true, now())", requirement, oldIncident);
        jdbcTemplate.update("INSERT INTO incident_task(id, incident_id, requirement_id, title, current_assignee_id, status, acceptance_criteria, dispatched_at, dispatched_by, version, source_draft_item_id, dispatch_confirmation_id, updated_at) VALUES (?, ?::uuid, ?, '排水', ?, 'IN_PROGRESS', '完成排水', now(), ?, 1, ?, ?::uuid, now())", task, oldIncident, requirement, responder, adminId, UUID.randomUUID().toString(), fixture.confirmationId());
        jdbcTemplate.update("INSERT INTO task_feedback(id, task_id, author_id, kind, submitted_at, content, assignment_version, task_version) VALUES (?, ?, ?, 'PROGRESS', now(), '已到场', 1, 1)", feedback, task, responder);
        String body = """
                {"expectedReportVersion":2,"expectedCurrentIncidentId":"%s","targetKind":"EXISTING",
                 "targetIncidentId":"%s","targetCampusId":null,"expectedTargetIncidentVersion":1,"reason":"现场核实归属目标事件"}
                """.formatted(oldIncident, target);
        String endpoint = "/api/v1/reports/" + reportId + "/link-corrections";
        postJson(endpoint, east, body, UUID.randomUUID().toString(), 404);
        String key = UUID.randomUUID().toString();
        var race = ConcurrencyRaceRunner.runHttpStatusRace(2, ignored -> mvc.perform(post(endpoint)
                .header("Authorization", "Bearer " + all).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus());
        assertThat(race.outcomes().stream().map(o -> o.result()).toList()).containsExactlyInAnyOrder(200, 201);
        JsonNode replay = postJson(endpoint, all, body, key, 200);
        assertThat(replay.path("replayed").asBoolean()).isTrue();
        postJson(endpoint, all, body.replace("现场核实归属目标事件", "不同理由"), key, 409);
        JsonNode history = getJson("/api/v1/reports/" + reportId + "/link-history", all, 200);
        assertThat(history.path("items").size()).isEqualTo(2);
        assertThat(history.path("items").get(0).path("validTo").isNull()).isFalse();
        assertThat(history.path("items").get(1).path("incidentId").asText()).isEqualTo(target);
        getJson("/api/v1/reports/" + reportId + "/link-history", east, 404);
        JsonNode secondPage = getJson("/api/v1/reports/" + reportId + "/link-history?page=2&size=1", all, 200);
        assertThat(secondPage.path("total").asInt()).isEqualTo(2);
        assertThat(secondPage.path("items").size()).isEqualTo(1);
        assertThat(secondPage.path("items").get(0).path("incidentId").asText()).isEqualTo(target);
        getJson("/api/v1/reports/" + reportId + "/link-history?page=1&size=1", east, 404);
        assertThat(getJson("/api/v1/reports/" + reportId + "/progress", student, 200)
                .path("linkedIncident").path("incidentId").asText()).isEqualTo(target);
        assertThat(jdbcTemplate.queryForObject("SELECT incident_id FROM incident_task WHERE id = ?", UUID.class, task).toString()).isEqualTo(oldIncident);
        assertThat(jdbcTemplate.queryForObject("SELECT task_id FROM task_feedback WHERE id = ?", UUID.class, feedback)).isEqualTo(task);
        String newBody = """
                {"expectedReportVersion":3,"expectedCurrentIncidentId":"%s","targetKind":"NEW",
                 "targetIncidentId":null,"targetCampusId":"%s","expectedTargetIncidentVersion":null,"reason":"新建事件继续跟踪"}
                """.formatted(target, EAST);
        JsonNode newResult = postJson(endpoint, all, newBody, UUID.randomUUID().toString(), 201);
        assertThat(newResult.path("incidentId").asText()).isNotEqualTo(target);
        assertThat(getJson("/api/v1/reports/" + reportId + "/link-history", all, 200).path("items").size()).isEqualTo(3);
    }

    private record NoticeFixture(String noticeId, String deliveryId, String confirmationId, int recipientCount) {}

    private NoticeFixture publishInitial(String token) throws Exception {
        JsonNode draft = postJson("/api/v1/action-drafts", token,
                "{\"actionType\":\"PUBLISH_NOTICE\",\"payload\":%s}".formatted(noticePayload("INITIAL", "西门积水，请注意安全。")), null, 201);
        JsonNode confirmation = confirm(token, draft, 0);
        String noticeId = draft.path("targetRef").asText();
        String confirmationId = confirmation.path("confirmationId").asText();
        JsonNode delivery = postJson("/api/v1/notices/" + noticeId + "/deliveries", token,
                "{\"deliveryKind\":\"INITIAL\",\"confirmationId\":\"%s\",\"expectedNoticeVersion\":0}".formatted(confirmationId), UUID.randomUUID().toString(), 201);
        return new NoticeFixture(noticeId, delivery.path("delivery").path("deliveryId").asText(), confirmationId,
                delivery.path("delivery").path("totalRecipients").asInt());
    }

    private String noticePayload(String kind, String body) {
        return """
                {"noticeKind":"WARNING","deliveryKind":"%s","title":"预警测试","body":"%s",
                 "campusIds":["%s"],"targetRoles":["STUDENT_STAFF"],"needsAck":true}
                """.formatted(kind, body, EAST);
    }

    private JsonNode confirm(String token, JsonNode draft, int version) throws Exception {
        return postJson("/api/v1/action-drafts/" + draft.path("draftId").asText() + "/confirmations", token,
                "{\"revisionNo\":1,\"expectedTargetVersion\":%d,\"reviewedAudienceDigest\":\"%s\"}"
                        .formatted(version, draft.path("audiencePreview").path("audienceDigest").asText()), null, 201);
    }

    private JsonNode createReport(String token, String campus) throws Exception {
        return postJson("/api/v1/reports", token,
                "{\"occurredCampusId\":\"%s\",\"location\":\"东门\",\"description\":\"现场积水\"}".formatted(campus), null, 201);
    }

    private JsonNode accept(String token, String reportId) throws Exception {
        return postJson("/api/v1/reports/" + reportId + "/reviews", token,
                "{\"decision\":\"ACCEPT_NEW_INCIDENT\",\"expectedVersion\":1,\"reason\":\"初次受理\"}", null, 200);
    }

    private String signIn(String login) throws Exception {
        return postJson("/api/v1/auth/sessions", null,
                "{\"login\":\"%s\",\"password\":\"campuswatch-demo\"}".formatted(login), null, 201).path("accessToken").asText();
    }

    private JsonNode postJson(String path, String token, String body, String key, int expected) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (key != null) request.header("Idempotency-Key", key);
        MvcResult result = mvc.perform(request).andExpect(status().is(expected)).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode getJson(String path, String token, int expected) throws Exception {
        MvcResult result = mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().is(expected)).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
}
