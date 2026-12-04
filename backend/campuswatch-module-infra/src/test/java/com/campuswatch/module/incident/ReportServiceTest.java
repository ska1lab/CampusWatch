package com.campuswatch.module.incident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.file.service.FileAssetService;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.file.service.FilePurpose;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.CreateReportRequest;
import com.campuswatch.module.incident.controller.vo.CreateReportSupplementRequest;
import com.campuswatch.module.incident.controller.vo.ReportProgressResponse;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentReportMapper;
import com.campuswatch.module.incident.dal.ReportAttachmentMapper;
import com.campuswatch.module.incident.dal.ReportIncidentLinkMapper;
import com.campuswatch.module.incident.dal.ReportSupplementMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentReportDO;
import com.campuswatch.module.incident.dal.dataobject.ReportSummaryRow;
import com.campuswatch.module.incident.service.ReportService;
import com.campuswatch.module.incident.service.ReportService.ReportWriteResult;
import com.campuswatch.module.notice.service.NoticeLookupService;
import com.campuswatch.module.notice.service.NoticeLookupService.ReceivedDeliverySnapshot;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-4222-8222-000000000004");
    private static final UUID OTHER_STUDENT_ID =
            UUID.fromString("22222222-2222-4222-8222-000000000005");
    private static final UUID DELIVERY_ID = UUID.fromString("99999999-9999-4999-8999-000000000001");
    private static final UUID NOTICE_ID = UUID.fromString("66666666-6666-4666-8666-000000000001");
    private static final UUID REPORT_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000001");
    private static final UUID FILE_ID = UUID.fromString("33333333-3333-4333-8333-000000000011");

    @Mock
    private IncidentReportMapper reportMapper;

    @Mock
    private ReportSupplementMapper supplementMapper;

    @Mock
    private ReportAttachmentMapper attachmentMapper;

    @Mock
    private IncidentMapper incidentMapper;

    @Mock
    private ReportIncidentLinkMapper linkMapper;

    @Mock
    private CampusDirectoryService campusDirectoryService;

    @Mock
    private FileAssetService fileAssetService;

    @Mock
    private NoticeLookupService noticeLookupService;

    @Mock
    private CommandReceiptService commandReceiptService;

    @Mock
    private AuditTrailService auditTrailService;

    private ReportService reportService;
    private final Instant fixedNow = Instant.parse("2026-12-05T08:30:00Z");

    @BeforeEach
    void setUp() {
        reportService =
                new ReportService(
                        reportMapper,
                        supplementMapper,
                        attachmentMapper,
                        incidentMapper,
                        linkMapper,
                        campusDirectoryService,
                        new IdentityAuthorizationService(null),
                        fileAssetService,
                        noticeLookupService,
                        commandReceiptService,
                        auditTrailService,
                        TransactionOperations.withoutTransaction(),
                        new ObjectMapper(),
                        Clock.fixed(fixedNow, ZoneOffset.UTC));
    }

    @Test
    void rejectsMissingLocatableLocationOrDescriptionWith422() {
        AuthenticatedActor student = studentActor(STUDENT_ID);
        when(campusDirectoryService.findSnapshotsByIds(Set.of(EAST_ID)))
                .thenReturn(List.of(new CampusSnapshot(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L)));

        CreateReportRequest blankLocation =
                new CreateReportRequest(EAST_ID, "   ", "教学楼三层有烟味", null, null, null);
        assertThatThrownBy(() -> reportService.createReport(student, blankLocation, null, "t-1"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        CreateReportRequest blankDescription =
                new CreateReportRequest(EAST_ID, "东校区三教302", "  ", null, null, null);
        assertThatThrownBy(() -> reportService.createReport(student, blankDescription, null, "t-2"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void rejectsUnreceivedSourceDeliveryWith404() {
        AuthenticatedActor student = studentActor(STUDENT_ID);
        when(campusDirectoryService.findSnapshotsByIds(Set.of(EAST_ID)))
                .thenReturn(List.of(new CampusSnapshot(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L)));
        when(noticeLookupService.findReceivedDelivery(DELIVERY_ID, STUDENT_ID))
                .thenReturn(Optional.empty());

        CreateReportRequest req =
                new CreateReportRequest(
                        EAST_ID, "东门地下通道", "积水漫过排水沟", null, DELIVERY_ID, List.of());

        assertThatThrownBy(() -> reportService.createReport(student, req, null, "t-3"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void allowsPhotoFreeInitialReportAndIdempotentReplayOrConflict() {
        AuthenticatedActor student = studentActor(STUDENT_ID);
        when(campusDirectoryService.findSnapshotsByIds(Set.of(EAST_ID)))
                .thenReturn(List.of(new CampusSnapshot(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L)));
        when(noticeLookupService.findReceivedDelivery(DELIVERY_ID, STUDENT_ID))
                .thenReturn(
                        Optional.of(
                                new ReceivedDeliverySnapshot(
                                        DELIVERY_ID, NOTICE_ID, "WARNING", "暴雨预警")));

        CreateReportRequest req =
                new CreateReportRequest(
                        EAST_ID, "东门地下通道北口", "积水没过脚踝，暂无照片", null, DELIVERY_ID, List.of());

        when(commandReceiptService.findByActorOperationAndKey(
                        STUDENT_ID, "CREATE_REPORT", "dup-key-1"))
                .thenReturn(Optional.empty());
        when(reportMapper.selectSummaryById(any())).thenReturn(sampleSummaryRow(STUDENT_ID, "PENDING_REVIEW"));
        when(attachmentMapper.selectByReportId(any())).thenReturn(List.of());
        when(supplementMapper.selectByReportId(any())).thenReturn(List.of());

        ReportWriteResult created = reportService.createReport(student, req, "dup-key-1", "t-4");
        assertThat(created.replayed()).isFalse();
        assertThat(created.response().reviewStatus()).isEqualTo("PENDING_REVIEW");
        verify(reportMapper).insertReport(any(IncidentReportDO.class));

        // Same key + different content -> 409 IDEMPOTENCY_CONFLICT
        when(commandReceiptService.findByActorOperationAndKey(
                        STUDENT_ID, "CREATE_REPORT", "dup-key-1"))
                .thenReturn(
                        Optional.of(
                                new CommandReceiptRecord(
                                        UUID.randomUUID(),
                                        STUDENT_ID,
                                        "CREATE_REPORT",
                                        "dup-key-1",
                                        "different-digest",
                                        null,
                                        REPORT_ID,
                                        "{}",
                                        fixedNow)));

        assertThatThrownBy(() -> reportService.createReport(student, req, "dup-key-1", "t-5"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT);
    }

    @Test
    void supplementAllowsPhotoFollowUpAndTransitionsNeedsInfoBackToPendingReview() {
        AuthenticatedActor student = studentActor(STUDENT_ID);
        IncidentReportDO locked = new IncidentReportDO();
        locked.setId(REPORT_ID);
        locked.setReporterId(STUDENT_ID);
        locked.setOccurredCampusId(EAST_ID);
        locked.setReviewStatus("NEEDS_INFO");
        locked.setVersion(2L);

        when(fileAssetService.findSnapshot(FILE_ID))
                .thenReturn(
                        Optional.of(
                                new FileAssetSnapshot(
                                        FILE_ID,
                                        STUDENT_ID,
                                        FilePurpose.REPORT_ATTACHMENT,
                                        "scene.png",
                                        "image/png",
                                        1024L,
                                        "abc",
                                        "PASSED",
                                        fixedNow)));
        when(reportMapper.selectByIdForUpdate(REPORT_ID)).thenReturn(locked);
        when(reportMapper.advanceAfterSupplement(REPORT_ID, 2L, "PENDING_REVIEW", fixedNow))
                .thenReturn(1);
        when(linkMapper.selectActiveByReportId(REPORT_ID)).thenReturn(null);
        when(reportMapper.selectSummaryById(REPORT_ID))
                .thenReturn(sampleSummaryRow(STUDENT_ID, "PENDING_REVIEW"));
        when(attachmentMapper.selectByReportId(REPORT_ID)).thenReturn(List.of());
        when(supplementMapper.selectByReportId(REPORT_ID)).thenReturn(List.of());

        // Attachment-only follow-up (empty content allowed when attachmentIds present)
        ReportWriteResult res =
                reportService.addSupplement(
                        student,
                        REPORT_ID,
                        new CreateReportSupplementRequest("", List.of(FILE_ID)),
                        null,
                        "t-6");
        assertThat(res.replayed()).isFalse();
        verify(supplementMapper).insertSupplement(any());
        verify(attachmentMapper).insertAttachmentIgnoreDuplicate(any());
        verify(reportMapper).advanceAfterSupplement(REPORT_ID, 2L, "PENDING_REVIEW", fixedNow);
    }

    @Test
    void progressHidesOtherReportersRecordsWith404() {
        AuthenticatedActor otherStudent = studentActor(OTHER_STUDENT_ID);
        when(reportMapper.selectSummaryById(REPORT_ID))
                .thenReturn(sampleSummaryRow(STUDENT_ID, "ACCEPTED"));

        assertThatThrownBy(() -> reportService.getReportProgress(otherStudent, REPORT_ID))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);

        AuthenticatedActor owner = studentActor(STUDENT_ID);
        ReportProgressResponse progress = reportService.getReportProgress(owner, REPORT_ID);
        assertThat(progress.reportId()).isEqualTo(REPORT_ID);
        assertThat(progress.statusSummary()).contains("待定级");
    }

    private static AuthenticatedActor studentActor(UUID id) {
        return new AuthenticatedActor(
                id,
                "student.east1",
                "陈晨",
                ActorRole.STUDENT_STAFF,
                EAST_ID,
                Set.of(),
                UUID.randomUUID(),
                Instant.parse("2026-12-06T08:00:00Z"));
    }

    private ReportSummaryRow sampleSummaryRow(UUID reporterId, String status) {
        ReportSummaryRow row = new ReportSummaryRow();
        row.setReportId(REPORT_ID);
        row.setReporterId(reporterId);
        row.setReporterName("陈晨");
        row.setOccurredCampusId(EAST_ID);
        row.setOccurredCampusCode("EAST");
        row.setOccurredCampusName("东校区");
        row.setLocation("东门地下通道北口");
        row.setDescription("积水漫过脚踝");
        row.setSubmittedAt(fixedNow);
        row.setReviewStatus(status);
        row.setAttachmentCount(0L);
        row.setSupplementCount(0L);
        row.setVersion(1L);
        if ("ACCEPTED".equals(status)) {
            row.setCurrentIncidentId(UUID.randomUUID());
            row.setCurrentIncidentCampusId(EAST_ID);
            row.setCurrentIncidentCampusName("东校区");
            row.setCurrentIncidentPhase("ACCEPTED");
            row.setCurrentIncidentRisk(null);
            row.setCurrentIncidentAcceptedAt(fixedNow);
        }
        return row;
    }
}
