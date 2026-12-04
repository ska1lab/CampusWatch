package com.campuswatch.module.knowledge.service;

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
import com.campuswatch.module.knowledge.controller.vo.CampusRefVO;
import com.campuswatch.module.knowledge.controller.vo.CreateKnowledgeSourceRequest;
import com.campuswatch.module.knowledge.controller.vo.CreateKnowledgeVersionRequest;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeClauseItemVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSourceListResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSourceVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeVersionDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeVersionSummaryVO;
import com.campuswatch.module.knowledge.controller.vo.ReviewKnowledgeVersionRequest;
import com.campuswatch.module.knowledge.dal.KbClauseMapper;
import com.campuswatch.module.knowledge.dal.KbSourceMapper;
import com.campuswatch.module.knowledge.dal.KbVersionMapper;
import com.campuswatch.module.knowledge.dal.dataobject.KbClauseVersionDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbSourceDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbVersionDO;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Application service for knowledge source cataloging, version submission, review, and index retries.
 */
@Service
public class KnowledgeManagementService {

    public static final String OP_CREATE_SOURCE = "CREATE_KB_SOURCE";
    public static final String OP_CREATE_VERSION = "CREATE_KB_VERSION";
    public static final String OP_REVIEW_VERSION = "REVIEW_KB_VERSION";
    public static final String OP_RETRY_INDEX = "RETRY_KB_INDEX";

    private final KbSourceMapper kbSourceMapper;
    private final KbVersionMapper kbVersionMapper;
    private final KbClauseMapper kbClauseMapper;
    private final FileAssetService fileAssetService;
    private final IdentityAuthorizationService authorizationService;
    private final CampusDirectoryService campusDirectoryService;
    private final KnowledgeIndexingService knowledgeIndexingService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public KnowledgeManagementService(
            KbSourceMapper kbSourceMapper,
            KbVersionMapper kbVersionMapper,
            KbClauseMapper kbClauseMapper,
            FileAssetService fileAssetService,
            IdentityAuthorizationService authorizationService,
            CampusDirectoryService campusDirectoryService,
            KnowledgeIndexingService knowledgeIndexingService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.kbSourceMapper = kbSourceMapper;
        this.kbVersionMapper = kbVersionMapper;
        this.kbClauseMapper = kbClauseMapper;
        this.fileAssetService = fileAssetService;
        this.authorizationService = authorizationService;
        this.campusDirectoryService = campusDirectoryService;
        this.knowledgeIndexingService = knowledgeIndexingService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public record CreateSourceResult(KnowledgeSourceVO source, boolean replayed) {}

    public record CreateVersionResult(KnowledgeVersionDetailResponse version, boolean replayed) {}

    public KnowledgeSourceListResponse listSources(
            AuthenticatedActor actor, UUID campusId, String keyword, int page, int size) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        if (page < 1 || size < 1 || size > 100) {
            throw BizException.validationError("分页参数无效：page >= 1，size 须在 1–100 之间");
        }
        String normalizedKeyword = keyword == null ? null : keyword.trim();
        int offset = (page - 1) * size;
        Map<UUID, CampusSnapshot> campusById = loadAllCampusMap();

        if (actor.isDutyAdmin()) {
            if (campusId != null && !actor.hasCampusGrant(campusId)) {
                throw BizException.forbidden("当前管理员未获该校区的管理授权");
            }
            Set<UUID> adminCampuses = actor.authorizedCampusIds();
            if (adminCampuses.isEmpty()) {
                return new KnowledgeSourceListResponse(page, size, 0, List.of());
            }
            long total =
                    kbSourceMapper.countAdminVisibleSources(
                            adminCampuses, campusId, normalizedKeyword);
            List<KbSourceDO> rows =
                    kbSourceMapper.selectAdminVisibleSources(
                            adminCampuses, campusId, normalizedKeyword, size, offset);
            List<KnowledgeSourceVO> items =
                    rows.stream()
                            .map(
                                    source ->
                                            toSourceVOForAdmin(
                                                    source, adminCampuses, campusId, campusById))
                            .toList();
            return new KnowledgeSourceListResponse(page, size, total, items);
        }

        UUID effectiveCampusId;
        if (actor.isResponder()) {
            if (campusId != null && !campusId.equals(actor.homeCampusId())) {
                throw BizException.forbidden("处置人员仅可查阅本人所属校区的公开知识目录");
            }
            effectiveCampusId = actor.homeCampusId();
        } else {
            if (campusId != null) {
                if (!campusById.containsKey(campusId)) {
                    throw BizException.validationError("所选校区不存在");
                }
                effectiveCampusId = campusId;
            } else {
                effectiveCampusId = actor.homeCampusId();
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        long total =
                kbSourceMapper.countPublicActiveSources(effectiveCampusId, now, normalizedKeyword);
        List<KbSourceDO> rows =
                kbSourceMapper.selectPublicActiveSources(
                        effectiveCampusId, now, normalizedKeyword, size, offset);
        List<KnowledgeSourceVO> items =
                rows.stream()
                        .map(
                                source ->
                                        toSourceVOForPublic(
                                                source, effectiveCampusId, now, campusById))
                        .toList();
        return new KnowledgeSourceListResponse(page, size, total, items);
    }

    public CreateSourceResult createSource(
            AuthenticatedActor actor, CreateKnowledgeSourceRequest request, String idempotencyKey) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        String sourceCode = request.sourceCode().trim().toUpperCase(Locale.ROOT);
        String title = request.title().trim();
        String publisher = request.publisher().trim();
        String publicOrigin = request.publicOrigin().trim();
        String summary = request.summary() == null ? null : request.summary().trim();
        if (sourceCode.length() < 2 || title.isEmpty() || publisher.isEmpty() || publicOrigin.isEmpty()) {
            throw BizException.validationError("来源编码、标题、发布单位与公开来源不能为空");
        }

        String trimmedKey = normalizeIdempotencyKey(idempotencyKey);
        String requestDigest =
                sha256Hex(sourceCode + "|" + title + "|" + publisher + "|" + publicOrigin + "|" + summary);

        if (trimmedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CREATE_SOURCE, trimmedKey);
            if (existing.isPresent()) {
                if (!requestDigest.equals(existing.get().requestDigest())) {
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同知识来源内容");
                }
                KbSourceDO existingSource = kbSourceMapper.selectById(existing.get().resultRef());
                if (existingSource == null) {
                    throw BizException.notFound("幂等回执对应的知识来源已不存在");
                }
                return new CreateSourceResult(
                        toSourceVOForAdmin(
                                existingSource, actor.authorizedCampusIds(), null, loadAllCampusMap()),
                        true);
            }
        }

        KbSourceDO created =
                transactionTemplate.execute(
                        status -> {
                            if (kbSourceMapper.selectBySourceCode(sourceCode) != null) {
                                throw BizException.conflict(
                                        ErrorCode.VERSION_CONFLICT,
                                        "来源编码已存在: " + sourceCode);
                            }
                            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                            KbSourceDO sourceDO = new KbSourceDO();
                            sourceDO.setId(UUID.randomUUID());
                            sourceDO.setSourceCode(sourceCode);
                            sourceDO.setTitle(title);
                            sourceDO.setPublisher(publisher);
                            sourceDO.setPublicOrigin(publicOrigin);
                            sourceDO.setSummary(summary);
                            sourceDO.setCreatedBy(actor.accountId());
                            sourceDO.setCreatedAt(now);
                            sourceDO.setUpdatedAt(now);
                            kbSourceMapper.insertSource(sourceDO);

                            if (trimmedKey != null) {
                                commandReceiptService.recordReceipt(
                                        actor.accountId(),
                                        OP_CREATE_SOURCE,
                                        trimmedKey,
                                        requestDigest,
                                        null,
                                        sourceDO.getId(),
                                        "{\"sourceId\":\""
                                                + sourceDO.getId()
                                                + "\",\"sourceCode\":\""
                                                + sourceCode
                                                + "\"}",
                                        now);
                            }
                            return sourceDO;
                        });

        return new CreateSourceResult(
                new KnowledgeSourceVO(
                        created.getId(),
                        created.getSourceCode(),
                        created.getTitle(),
                        created.getPublisher(),
                        created.getPublicOrigin(),
                        created.getSummary(),
                        created.getCreatedBy(),
                        created.getCreatedAt(),
                        created.getUpdatedAt(),
                        List.of()),
                false);
    }

    public CreateVersionResult createVersion(
            AuthenticatedActor actor,
            UUID sourceId,
            CreateKnowledgeVersionRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        KbSourceDO source = kbSourceMapper.selectById(sourceId);
        if (source == null) {
            throw BizException.notFound("知识来源不存在");
        }

        String edition = request.edition().trim();
        if (edition.isEmpty()) {
            throw BizException.validationError("版本号 edition 不能为空");
        }
        KnowledgeScopeType scopeType = parseScopeType(request.scopeType());
        Map<UUID, CampusSnapshot> campusById = loadAllCampusMap();
        List<UUID> resolvedCampusIds =
                resolveAndAuthorizeScopeCampuses(actor, scopeType, request.campusIds(), campusById);

        FileAssetSnapshot fileSnapshot =
                fileAssetService
                        .findSnapshot(request.fileId())
                        .orElseThrow(() -> BizException.notFound("关联文件不存在"));
        if (fileSnapshot.purpose() != FilePurpose.KNOWLEDGE_SOURCE
                || !FileAssetService.VALIDATION_STATUS_PASSED.equals(fileSnapshot.validationStatus())) {
            throw BizException.validationError("仅允许关联校验通过的 KNOWLEDGE_SOURCE 类型文件");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant validFrom =
                request.validFrom() != null
                        ? request.validFrom().truncatedTo(ChronoUnit.MICROS)
                        : now;
        Instant validUntil =
                request.validUntil() != null
                        ? request.validUntil().truncatedTo(ChronoUnit.MICROS)
                        : null;
        if (validUntil != null && !validUntil.isAfter(validFrom)) {
            throw BizException.validationError("validUntil 必须晚于 validFrom");
        }
        String changeSummary =
                request.changeSummary() == null ? null : request.changeSummary().trim();

        String trimmedKey = normalizeIdempotencyKey(idempotencyKey);
        String requestDigest =
                sha256Hex(
                        sourceId
                                + "|"
                                + edition
                                + "|"
                                + request.fileId()
                                + "|"
                                + scopeType.name()
                                + "|"
                                + resolvedCampusIds
                                + "|"
                                + validFrom
                                + "|"
                                + validUntil
                                + "|"
                                + changeSummary);

        if (trimmedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CREATE_VERSION, trimmedKey);
            if (existing.isPresent()) {
                if (!requestDigest.equals(existing.get().requestDigest())) {
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的版本提交内容");
                }
                return new CreateVersionResult(
                        buildVersionDetail(existing.get().resultRef(), campusById), true);
            }
        }

        KbVersionDO persistedVersion =
                transactionTemplate.execute(
                        status -> {
                            if (kbVersionMapper.selectBySourceAndEdition(sourceId, edition) != null) {
                                throw BizException.conflict(
                                        ErrorCode.VERSION_CONFLICT,
                                        "该知识来源下版本号已存在: " + edition);
                            }
                            KbVersionDO versionDO = new KbVersionDO();
                            versionDO.setId(UUID.randomUUID());
                            versionDO.setSourceId(sourceId);
                            versionDO.setEdition(edition);
                            versionDO.setFileId(fileSnapshot.fileId());
                            versionDO.setDigest(fileSnapshot.digest());
                            versionDO.setScopeType(scopeType.name());
                            versionDO.setStatus(KnowledgeVersionStatus.DRAFT.name());
                            versionDO.setIndexStatus(KnowledgeIndexStatus.PENDING.name());
                            versionDO.setFailureStep(null);
                            versionDO.setFailureMessage(null);
                            versionDO.setIndexAttemptCount(0);
                            versionDO.setValidFrom(validFrom);
                            versionDO.setValidUntil(validUntil);
                            versionDO.setChangeSummary(changeSummary);
                            versionDO.setVersion(1L);
                            versionDO.setCreatedBy(actor.accountId());
                            versionDO.setCreatedAt(now);
                            versionDO.setUpdatedAt(now);
                            kbVersionMapper.insertVersion(versionDO);

                            for (UUID cid : resolvedCampusIds) {
                                kbVersionMapper.insertVersionCampus(versionDO.getId(), cid);
                            }
                            kbSourceMapper.touchUpdatedAt(sourceId, now);

                            if (trimmedKey != null) {
                                commandReceiptService.recordReceipt(
                                        actor.accountId(),
                                        OP_CREATE_VERSION,
                                        trimmedKey,
                                        requestDigest,
                                        null,
                                        versionDO.getId(),
                                        "{\"versionId\":\""
                                                + versionDO.getId()
                                                + "\",\"edition\":\""
                                                + edition
                                                + "\"}",
                                        now);
                            }
                            return versionDO;
                        });

        // Execute parsing, deterministic chunking, and embedding outside initial transaction
        knowledgeIndexingService.executeIndexing(
                source, persistedVersion, resolvedCampusIds, actor, traceId);

        return new CreateVersionResult(buildVersionDetail(persistedVersion.getId(), campusById), false);
    }

    public KnowledgeVersionDetailResponse getVersionDetail(AuthenticatedActor actor, UUID versionId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        KbVersionDO version = kbVersionMapper.selectById(versionId);
        if (version == null) {
            throw BizException.notFound("知识版本不存在");
        }
        List<UUID> versionCampusIds = kbVersionMapper.selectCampusIdsByVersionId(versionId);
        if (!hasReadAccessForAdmin(actor, version, versionCampusIds)) {
            throw BizException.notFound("知识版本不存在或无权查看");
        }
        return buildVersionDetail(versionId, loadAllCampusMap());
    }

    public KnowledgeVersionDetailResponse reviewVersion(
            AuthenticatedActor actor,
            UUID versionId,
            ReviewKnowledgeVersionRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        KnowledgeReviewDecision decision = parseReviewDecision(request.decision());
        String reason = request.reason().trim();
        if (reason.isEmpty()) {
            throw BizException.validationError("审核理由不能为空");
        }

        Map<UUID, CampusSnapshot> campusById = loadAllCampusMap();
        KbVersionDO precheck = kbVersionMapper.selectById(versionId);
        if (precheck == null) {
            throw BizException.notFound("知识版本不存在");
        }
        List<UUID> versionCampusIds = kbVersionMapper.selectCampusIdsByVersionId(versionId);
        enforceAdminWriteAccess(actor, precheck, versionCampusIds, campusById);

        String trimmedKey = normalizeIdempotencyKey(idempotencyKey);
        List<String> materialKeys = normalizeClauseKeys(request.materialChangedClauseKeys());
        String requestDigest =
                sha256Hex(
                        versionId
                                + "|"
                                + decision.name()
                                + "|"
                                + request.expectedVersion()
                                + "|"
                                + reason
                                + "|"
                                + request.validFrom()
                                + "|"
                                + request.validUntil()
                                + "|"
                                + request.supersedesVersionId()
                                + "|"
                                + materialKeys);

        if (trimmedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_REVIEW_VERSION, trimmedKey);
            if (existing.isPresent()) {
                if (!requestDigest.equals(existing.get().requestDigest())) {
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的审核内容");
                }
                return buildVersionDetail(versionId, campusById);
            }
        }

        transactionTemplate.executeWithoutResult(
                status -> {
                    KbVersionDO locked = kbVersionMapper.selectByIdForUpdate(versionId);
                    if (locked == null) {
                        throw BizException.notFound("知识版本不存在");
                    }
                    if (!locked.getVersion().equals(request.expectedVersion())) {
                        throw BizException.conflict(
                                ErrorCode.VERSION_CONFLICT,
                                "版本已发生变化，请刷新后重试（expectedVersion="
                                        + request.expectedVersion()
                                        + ", actual="
                                        + locked.getVersion()
                                        + "）");
                    }

                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    String fromState = locked.getStatus();
                    Instant nextValidFrom =
                            request.validFrom() != null
                                    ? request.validFrom().truncatedTo(ChronoUnit.MICROS)
                                    : locked.getValidFrom();
                    Instant nextValidUntil =
                            request.validUntil() != null
                                    ? request.validUntil().truncatedTo(ChronoUnit.MICROS)
                                    : locked.getValidUntil();

                    UUID supersedesId =
                            request.supersedesVersionId() != null
                                    ? request.supersedesVersionId()
                                    : locked.getSupersedesVersionId();

                    if (decision == KnowledgeReviewDecision.APPROVE) {
                        if (KnowledgeVersionStatus.WITHDRAWN.name().equals(locked.getStatus())) {
                            throw BizException.conflict(
                                    ErrorCode.VERSION_CONFLICT, "已撤回的知识版本不能再次启用");
                        }
                        if (!KnowledgeIndexStatus.READY.name().equals(locked.getIndexStatus())) {
                            throw BizException.conflict(
                                    ErrorCode.INDEX_NOT_READY,
                                    "当前版本索引尚未就绪（indexStatus="
                                            + locked.getIndexStatus()
                                            + "），请先完成解析与索引后再启用");
                        }
                        if (nextValidUntil != null && !nextValidUntil.isAfter(nextValidFrom)) {
                            throw BizException.validationError("validUntil 必须晚于 validFrom");
                        }
                        if (supersedesId != null) {
                            if (supersedesId.equals(versionId)) {
                                throw BizException.validationError("supersedesVersionId 不能指向当前版本自身");
                            }
                            KbVersionDO superseded = kbVersionMapper.selectById(supersedesId);
                            if (superseded == null
                                    || !superseded.getSourceId().equals(locked.getSourceId())) {
                                throw BizException.validationError("supersedesVersionId 必须属于同一知识来源");
                            }
                        }
                        int updated =
                                kbVersionMapper.updateReviewDecision(
                                        versionId,
                                        locked.getVersion(),
                                        KnowledgeVersionStatus.ACTIVE.name(),
                                        nextValidFrom,
                                        nextValidUntil,
                                        supersedesId,
                                        actor.accountId(),
                                        now,
                                        reason,
                                        now);
                        if (updated != 1) {
                            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "版本审核并发冲突");
                        }
                        kbClauseMapper.updateValidityByVersionId(
                                versionId, nextValidFrom, nextValidUntil);
                        for (String clauseKey : materialKeys) {
                            kbClauseMapper.incrementMaterialRevision(
                                    locked.getSourceId(), clauseKey, now);
                        }
                        kbSourceMapper.touchUpdatedAt(locked.getSourceId(), now);

                        recordReviewAuditFact(
                                locked,
                                versionCampusIds,
                                actor,
                                now,
                                "KNOWLEDGE_VERSION_APPROVED",
                                fromState,
                                KnowledgeVersionStatus.ACTIVE.name(),
                                reason,
                                materialKeys);
                    } else {
                        if (KnowledgeVersionStatus.WITHDRAWN.name().equals(locked.getStatus())) {
                            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "该版本已处于撤回状态");
                        }
                        int updated =
                                kbVersionMapper.updateReviewDecision(
                                        versionId,
                                        locked.getVersion(),
                                        KnowledgeVersionStatus.WITHDRAWN.name(),
                                        locked.getValidFrom(),
                                        locked.getValidUntil(),
                                        locked.getSupersedesVersionId(),
                                        actor.accountId(),
                                        now,
                                        reason,
                                        now);
                        if (updated != 1) {
                            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "版本撤回并发冲突");
                        }
                        kbClauseMapper.markWithdrawnByVersionId(versionId, now);
                        kbSourceMapper.touchUpdatedAt(locked.getSourceId(), now);

                        recordReviewAuditFact(
                                locked,
                                versionCampusIds,
                                actor,
                                now,
                                "KNOWLEDGE_VERSION_WITHDRAWN",
                                fromState,
                                KnowledgeVersionStatus.WITHDRAWN.name(),
                                reason,
                                List.of());
                    }

                    if (trimmedKey != null) {
                        commandReceiptService.recordReceipt(
                                actor.accountId(),
                                OP_REVIEW_VERSION,
                                trimmedKey,
                                requestDigest,
                                null,
                                versionId,
                                "{\"versionId\":\""
                                        + versionId
                                        + "\",\"decision\":\""
                                        + decision.name()
                                        + "\"}",
                                now);
                    }
                });

        return buildVersionDetail(versionId, campusById);
    }

    public KnowledgeVersionDetailResponse retryIndexAttempt(
            AuthenticatedActor actor, UUID versionId, String idempotencyKey, String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        Map<UUID, CampusSnapshot> campusById = loadAllCampusMap();
        KbVersionDO version = kbVersionMapper.selectById(versionId);
        if (version == null) {
            throw BizException.notFound("知识版本不存在");
        }
        List<UUID> versionCampusIds = kbVersionMapper.selectCampusIdsByVersionId(versionId);
        enforceAdminWriteAccess(actor, version, versionCampusIds, campusById);
        if (KnowledgeVersionStatus.WITHDRAWN.name().equals(version.getStatus())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "已撤回的版本不允许重新索引");
        }

        String trimmedKey = normalizeIdempotencyKey(idempotencyKey);
        String requestDigest = sha256Hex("RETRY|" + versionId);
        if (trimmedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_RETRY_INDEX, trimmedKey);
            if (existing.isPresent()) {
                if (!requestDigest.equals(existing.get().requestDigest())) {
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的重试目标");
                }
                return buildVersionDetail(versionId, campusById);
            }
        }

        KbSourceDO source = kbSourceMapper.selectById(version.getSourceId());
        knowledgeIndexingService.executeIndexing(source, version, versionCampusIds, actor, traceId);

        if (trimmedKey != null) {
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            transactionTemplate.executeWithoutResult(
                    status ->
                            commandReceiptService.recordReceipt(
                                    actor.accountId(),
                                    OP_RETRY_INDEX,
                                    trimmedKey,
                                    requestDigest,
                                    null,
                                    versionId,
                                    "{\"versionId\":\"" + versionId + "\"}",
                                    now));
        }
        return buildVersionDetail(versionId, campusById);
    }

    private void recordReviewAuditFact(
            KbVersionDO locked,
            List<UUID> versionCampusIds,
            AuthenticatedActor actor,
            Instant now,
            String kind,
            String fromState,
            String toState,
            String reason,
            List<String> materialKeys) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("sourceId", locked.getSourceId().toString());
        details.put("edition", locked.getEdition());
        details.put("reason", reason);
        details.put("materialChangedClauseKeys", materialKeys);
        String detailsJson = objectMapper.writeValueAsString(details);
        UUID campusRef = versionCampusIds.isEmpty() ? null : versionCampusIds.get(0);
        auditTrailService.recordFact(
                "knowledge",
                locked.getId(),
                locked.getVersion() + 1,
                1,
                kind,
                campusRef,
                actor.accountId(),
                now,
                fromState,
                toState,
                null,
                "ADMIN",
                detailsJson);
    }

    private KnowledgeVersionDetailResponse buildVersionDetail(
            UUID versionId, Map<UUID, CampusSnapshot> campusById) {
        KbVersionDO version = kbVersionMapper.selectById(versionId);
        if (version == null) {
            throw BizException.notFound("知识版本不存在");
        }
        KbSourceDO source = kbSourceMapper.selectById(version.getSourceId());
        Optional<FileAssetSnapshot> fileOpt = fileAssetService.findSnapshot(version.getFileId());
        List<UUID> campusIds = kbVersionMapper.selectCampusIdsByVersionId(versionId);
        List<CampusRefVO> campusRefs = toCampusRefs(version.getScopeType(), campusIds, campusById);

        List<KbClauseVersionDO> clauseRows = kbClauseMapper.selectClauseVersionsByVersionId(versionId);
        List<KnowledgeClauseItemVO> clauses =
                clauseRows.stream()
                        .map(
                                cv ->
                                        new KnowledgeClauseItemVO(
                                                cv.getId(),
                                                cv.getClauseId(),
                                                cv.getClauseKey(),
                                                cv.getLocator(),
                                                cv.getClauseTitle(),
                                                cv.getOriginalText(),
                                                cv.getMaterialRevision() == null
                                                        ? 1L
                                                        : cv.getMaterialRevision(),
                                                cv.getChunkCount() == null ? 0 : cv.getChunkCount(),
                                                cv.getValidFrom(),
                                                cv.getValidUntil(),
                                                cv.getWithdrawnAt()))
                        .toList();
        int chunkCount = clauses.stream().mapToInt(KnowledgeClauseItemVO::chunkCount).sum();

        return new KnowledgeVersionDetailResponse(
                version.getId(),
                source.getId(),
                source.getSourceCode(),
                source.getTitle(),
                source.getPublisher(),
                source.getPublicOrigin(),
                version.getEdition(),
                version.getFileId(),
                fileOpt.map(FileAssetSnapshot::originalFilename).orElse(""),
                fileOpt.map(FileAssetSnapshot::mediaType).orElse(""),
                version.getDigest(),
                version.getStatus(),
                version.getIndexStatus(),
                version.getFailureStep(),
                version.getFailureMessage(),
                version.getIndexAttemptCount() == null ? 0 : version.getIndexAttemptCount(),
                version.getScopeType(),
                campusRefs,
                version.getValidFrom(),
                version.getValidUntil(),
                version.getChangeSummary(),
                version.getSupersedesVersionId(),
                version.getReviewedBy(),
                version.getReviewedAt(),
                version.getReviewReason(),
                version.getVersion(),
                clauses.size(),
                chunkCount,
                version.getCreatedBy(),
                version.getCreatedAt(),
                version.getUpdatedAt(),
                clauses);
    }

    private KnowledgeSourceVO toSourceVOForAdmin(
            KbSourceDO source,
            Set<UUID> adminCampuses,
            UUID filterCampusId,
            Map<UUID, CampusSnapshot> campusById) {
        List<KbVersionDO> versions = kbVersionMapper.selectBySourceId(source.getId());
        List<KnowledgeVersionSummaryVO> visible = new ArrayList<>();
        for (KbVersionDO v : versions) {
            List<UUID> cids = kbVersionMapper.selectCampusIdsByVersionId(v.getId());
            boolean overlapsAdmin =
                    KnowledgeScopeType.ALL_CAMPUSES.name().equals(v.getScopeType())
                            || cids.stream().anyMatch(adminCampuses::contains);
            boolean matchesFilter =
                    filterCampusId == null
                            || KnowledgeScopeType.ALL_CAMPUSES.name().equals(v.getScopeType())
                            || cids.contains(filterCampusId);
            if (overlapsAdmin && matchesFilter) {
                visible.add(toVersionSummary(v, cids, campusById));
            }
        }
        return new KnowledgeSourceVO(
                source.getId(),
                source.getSourceCode(),
                source.getTitle(),
                source.getPublisher(),
                source.getPublicOrigin(),
                source.getSummary(),
                source.getCreatedBy(),
                source.getCreatedAt(),
                source.getUpdatedAt(),
                visible);
    }

    private KnowledgeSourceVO toSourceVOForPublic(
            KbSourceDO source, UUID campusId, Instant asOf, Map<UUID, CampusSnapshot> campusById) {
        List<KbVersionDO> versions = kbVersionMapper.selectBySourceId(source.getId());
        List<KnowledgeVersionSummaryVO> visible = new ArrayList<>();
        for (KbVersionDO v : versions) {
            if (!KnowledgeFileDownloadAccessPolicy.isActiveReadyAndValid(v, asOf)) {
                continue;
            }
            List<UUID> cids = kbVersionMapper.selectCampusIdsByVersionId(v.getId());
            boolean applies =
                    KnowledgeScopeType.ALL_CAMPUSES.name().equals(v.getScopeType())
                            || cids.contains(campusId);
            if (applies) {
                visible.add(toVersionSummary(v, cids, campusById));
            }
        }
        return new KnowledgeSourceVO(
                source.getId(),
                source.getSourceCode(),
                source.getTitle(),
                source.getPublisher(),
                source.getPublicOrigin(),
                source.getSummary(),
                source.getCreatedBy(),
                source.getCreatedAt(),
                source.getUpdatedAt(),
                visible);
    }

    private KnowledgeVersionSummaryVO toVersionSummary(
            KbVersionDO version, List<UUID> campusIds, Map<UUID, CampusSnapshot> campusById) {
        String filename =
                fileAssetService
                        .findSnapshot(version.getFileId())
                        .map(FileAssetSnapshot::originalFilename)
                        .orElse("");
        return new KnowledgeVersionSummaryVO(
                version.getId(),
                version.getEdition(),
                version.getFileId(),
                filename,
                version.getStatus(),
                version.getIndexStatus(),
                version.getFailureStep(),
                version.getScopeType(),
                toCampusRefs(version.getScopeType(), campusIds, campusById),
                version.getValidFrom(),
                version.getValidUntil(),
                kbClauseMapper.countClausesByVersionId(version.getId()),
                kbClauseMapper.countChunksByVersionId(version.getId()),
                version.getVersion(),
                version.getCreatedAt());
    }

    static List<CampusRefVO> toCampusRefs(
            String scopeType, List<UUID> campusIds, Map<UUID, CampusSnapshot> campusById) {
        if (KnowledgeScopeType.ALL_CAMPUSES.name().equals(scopeType)) {
            return campusById.values().stream()
                    .sorted(Comparator.comparing(CampusSnapshot::code))
                    .map(c -> new CampusRefVO(c.id(), c.code(), c.name()))
                    .toList();
        }
        return campusIds.stream()
                .map(campusById::get)
                .filter(c -> c != null)
                .sorted(Comparator.comparing(CampusSnapshot::code))
                .map(c -> new CampusRefVO(c.id(), c.code(), c.name()))
                .toList();
    }

    private List<UUID> resolveAndAuthorizeScopeCampuses(
            AuthenticatedActor actor,
            KnowledgeScopeType scopeType,
            List<UUID> requestedCampusIds,
            Map<UUID, CampusSnapshot> campusById) {
        if (scopeType == KnowledgeScopeType.ALL_CAMPUSES) {
            Set<UUID> allCampusIds = campusById.keySet();
            if (!actor.authorizedCampusIds().containsAll(allCampusIds)) {
                throw BizException.forbidden("维护全校通用（ALL_CAMPUSES）知识版本需要全部校区的管理授权");
            }
            return allCampusIds.stream().sorted().toList();
        }
        if (requestedCampusIds == null || requestedCampusIds.isEmpty()) {
            throw BizException.validationError("SPECIFIC_CAMPUSES 范围必须至少选择一个适用校区");
        }
        Set<UUID> dedup = new LinkedHashSet<>();
        for (UUID cid : requestedCampusIds) {
            if (cid == null || !campusById.containsKey(cid)) {
                throw BizException.validationError("包含无效的校区 ID");
            }
            dedup.add(cid);
        }
        authorizationService.requireAllAdminCampusGrants(actor, dedup);
        return dedup.stream().sorted().toList();
    }

    private boolean hasReadAccessForAdmin(
            AuthenticatedActor actor, KbVersionDO version, List<UUID> versionCampusIds) {
        if (KnowledgeScopeType.ALL_CAMPUSES.name().equals(version.getScopeType())) {
            return !actor.authorizedCampusIds().isEmpty();
        }
        return versionCampusIds.stream().anyMatch(actor::hasCampusGrant);
    }

    private void enforceAdminWriteAccess(
            AuthenticatedActor actor,
            KbVersionDO version,
            List<UUID> versionCampusIds,
            Map<UUID, CampusSnapshot> campusById) {
        if (!hasReadAccessForAdmin(actor, version, versionCampusIds)) {
            throw BizException.notFound("知识版本不存在或无权访问");
        }
        if (KnowledgeScopeType.ALL_CAMPUSES.name().equals(version.getScopeType())) {
            if (!actor.authorizedCampusIds().containsAll(campusById.keySet())) {
                throw BizException.forbidden("审核或管理全校通用版本需要全部校区的管理授权");
            }
            return;
        }
        for (UUID cid : versionCampusIds) {
            if (!actor.hasCampusGrant(cid)) {
                throw BizException.forbidden("该版本覆盖多个校区，当前管理员缺少部分校区的管理授权");
            }
        }
    }

    private Map<UUID, CampusSnapshot> loadAllCampusMap() {
        return campusDirectoryService.listAllCampusSnapshots().stream()
                .collect(Collectors.toMap(CampusSnapshot::id, Function.identity()));
    }

    private static KnowledgeScopeType parseScopeType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.validationError("适用范围 scopeType 不能为空");
        }
        try {
            return KnowledgeScopeType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw BizException.validationError("不支持的适用范围类型: " + raw);
        }
    }

    private static KnowledgeReviewDecision parseReviewDecision(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.validationError("审核决定 decision 不能为空");
        }
        try {
            return KnowledgeReviewDecision.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw BizException.validationError("审核决定仅支持 APPROVE 或 WITHDRAW");
        }
    }

    private static List<String> normalizeClauseKeys(List<String> rawKeys) {
        if (rawKeys == null || rawKeys.isEmpty()) {
            return List.of();
        }
        return rawKeys.stream()
                .filter(k -> k != null && !k.isBlank())
                .map(String::trim)
                .distinct()
                .sorted()
                .toList();
    }

    private static String normalizeIdempotencyKey(String key) {
        if (key == null) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 128) {
            throw BizException.validationError("Idempotency-Key 长度不能超过 128 个字符");
        }
        return trimmed;
    }

    private static String sha256Hex(String input) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
