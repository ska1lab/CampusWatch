package com.campuswatch.module.knowledge.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.file.service.FileAssetService;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.knowledge.controller.vo.CampusRefVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeClauseDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchHitVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchRequest;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchResponse;
import com.campuswatch.module.knowledge.dal.KbClauseMapper;
import com.campuswatch.module.knowledge.dal.KbSourceMapper;
import com.campuswatch.module.knowledge.dal.KbVectorStoreMapper;
import com.campuswatch.module.knowledge.dal.KbVersionMapper;
import com.campuswatch.module.knowledge.dal.dataobject.KbChunkDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbClauseVersionDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbSearchHitRow;
import com.campuswatch.module.knowledge.dal.dataobject.KbSourceDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbVersionDO;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Scope-, validity-, and readiness-filtered pgvector clause retrieval and clause provenance lookup.
 */
@Service
public class KnowledgeSearchService {

    private final KnowledgeEmbeddingPort embeddingPort;
    private final KbVectorStoreMapper kbVectorStoreMapper;
    private final KbClauseMapper kbClauseMapper;
    private final KbVersionMapper kbVersionMapper;
    private final KbSourceMapper kbSourceMapper;
    private final FileAssetService fileAssetService;
    private final CampusDirectoryService campusDirectoryService;
    private final Clock clock;

    public KnowledgeSearchService(
            KnowledgeEmbeddingPort embeddingPort,
            KbVectorStoreMapper kbVectorStoreMapper,
            KbClauseMapper kbClauseMapper,
            KbVersionMapper kbVersionMapper,
            KbSourceMapper kbSourceMapper,
            FileAssetService fileAssetService,
            CampusDirectoryService campusDirectoryService,
            Clock clock) {
        this.embeddingPort = embeddingPort;
        this.kbVectorStoreMapper = kbVectorStoreMapper;
        this.kbClauseMapper = kbClauseMapper;
        this.kbVersionMapper = kbVersionMapper;
        this.kbSourceMapper = kbSourceMapper;
        this.fileAssetService = fileAssetService;
        this.campusDirectoryService = campusDirectoryService;
        this.clock = clock;
    }

    public KnowledgeSearchResponse search(AuthenticatedActor actor, KnowledgeSearchRequest request) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        String query = request.query().trim();
        if (query.isEmpty()) {
            throw BizException.validationError("检索关键词不能为空");
        }
        int topK = request.topK() == null ? 5 : request.topK();
        if (topK < 1 || topK > 20) {
            throw BizException.validationError("topK 须在 1–20 之间");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant asOf;
        if (request.asOf() != null) {
            if (!actor.isDutyAdmin()) {
                throw BizException.forbidden("仅值班管理员可指定历史检索时点 asOf");
            }
            asOf = request.asOf().truncatedTo(ChronoUnit.MICROS);
        } else {
            asOf = now;
        }

        Map<UUID, CampusSnapshot> campusById = loadAllCampusMap();
        List<UUID> effectiveCampusIds = resolveSearchCampuses(actor, request.campusId(), campusById);
        if (effectiveCampusIds.isEmpty()) {
            return new KnowledgeSearchResponse(query, asOf, List.of(), 0, List.of());
        }

        float[] queryEmbedding = embeddingPort.embed(query);
        String vectorLiteral = VectorLiteralFormatter.format(queryEmbedding);

        List<KbSearchHitRow> rows =
                kbVectorStoreMapper.searchActiveClauses(
                        vectorLiteral, effectiveCampusIds, request.sourceId(), asOf, topK);

        Map<UUID, List<UUID>> versionCampusCache = new HashMap<>();
        List<KnowledgeSearchHitVO> hits =
                rows.stream()
                        .map(
                                row -> {
                                    List<UUID> vCampuses =
                                            versionCampusCache.computeIfAbsent(
                                                    row.getVersionId(),
                                                    kbVersionMapper::selectCampusIdsByVersionId);
                                    List<CampusRefVO> campusRefs =
                                            KnowledgeManagementService.toCampusRefs(
                                                    row.getScopeType(), vCampuses, campusById);
                                    double roundedScore =
                                            Math.round(
                                                            (row.getScore() == null
                                                                            ? 0.0
                                                                            : row.getScore())
                                                                    * 10000.0)
                                                    / 10000.0;
                                    return new KnowledgeSearchHitVO(
                                            row.getChunkId(),
                                            row.getClauseVersionId(),
                                            row.getClauseId(),
                                            row.getClauseKey(),
                                            row.getVersionId(),
                                            row.getEdition(),
                                            row.getSourceId(),
                                            row.getSourceCode(),
                                            row.getSourceTitle(),
                                            row.getPublisher(),
                                            row.getLocator(),
                                            row.getClauseTitle(),
                                            row.getChunkContent(),
                                            row.getStartOffset(),
                                            row.getEndOffset(),
                                            roundedScore,
                                            row.getScopeType(),
                                            campusRefs,
                                            row.getValidFrom(),
                                            row.getValidUntil(),
                                            row.getFileId());
                                })
                        .toList();

        return new KnowledgeSearchResponse(query, asOf, effectiveCampusIds, hits.size(), hits);
    }

    public KnowledgeClauseDetailResponse getClauseDetail(
            AuthenticatedActor actor, UUID clauseVersionId) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        KbClauseVersionDO cv = kbClauseMapper.selectClauseVersionById(clauseVersionId);
        if (cv == null) {
            throw BizException.notFound("条款版本不存在");
        }
        KbVersionDO version = kbVersionMapper.selectById(cv.getVersionId());
        if (version == null) {
            throw BizException.notFound("条款关联的知识版本不存在");
        }
        List<UUID> versionCampuses = kbVersionMapper.selectCampusIdsByVersionId(version.getId());
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        if (!canViewClause(actor, version, cv, versionCampuses, now)) {
            throw BizException.notFound("条款不存在或无权查看");
        }

        KbSourceDO source = kbSourceMapper.selectById(version.getSourceId());
        Map<UUID, CampusSnapshot> campusById = loadAllCampusMap();
        List<CampusRefVO> campusRefs =
                KnowledgeManagementService.toCampusRefs(
                        version.getScopeType(), versionCampuses, campusById);
        Optional<FileAssetSnapshot> fileOpt = fileAssetService.findSnapshot(version.getFileId());

        KbClauseVersionDO prev =
                cv.getClauseOrder() > 0
                        ? kbClauseMapper.selectClauseVersionByOrder(
                                version.getId(), cv.getClauseOrder() - 1)
                        : null;
        KbClauseVersionDO next =
                kbClauseMapper.selectClauseVersionByOrder(version.getId(), cv.getClauseOrder() + 1);

        List<KbChunkDO> chunks = kbClauseMapper.selectChunksByClauseVersionId(clauseVersionId);

        return new KnowledgeClauseDetailResponse(
                cv.getId(),
                cv.getClauseId(),
                cv.getClauseKey(),
                cv.getMaterialRevision() == null ? 1L : cv.getMaterialRevision(),
                cv.getLocator(),
                cv.getClauseTitle(),
                cv.getOriginalText(),
                cv.getValidFrom(),
                cv.getValidUntil(),
                cv.getWithdrawnAt(),
                new KnowledgeClauseDetailResponse.SourceInfo(
                        source.getId(),
                        source.getSourceCode(),
                        source.getTitle(),
                        source.getPublisher(),
                        source.getPublicOrigin()),
                new KnowledgeClauseDetailResponse.VersionInfo(
                        version.getId(),
                        version.getEdition(),
                        version.getStatus(),
                        version.getIndexStatus(),
                        version.getScopeType(),
                        campusRefs,
                        version.getValidFrom(),
                        version.getValidUntil(),
                        version.getSupersedesVersionId(),
                        version.getFileId(),
                        fileOpt.map(FileAssetSnapshot::originalFilename).orElse(""),
                        fileOpt.map(FileAssetSnapshot::mediaType).orElse("")),
                prev == null
                        ? null
                        : new KnowledgeClauseDetailResponse.AdjacentClauseRef(
                                prev.getId(),
                                prev.getClauseKey(),
                                prev.getLocator(),
                                prev.getClauseTitle()),
                next == null
                        ? null
                        : new KnowledgeClauseDetailResponse.AdjacentClauseRef(
                                next.getId(),
                                next.getClauseKey(),
                                next.getLocator(),
                                next.getClauseTitle()),
                chunks.stream()
                        .map(
                                ck ->
                                        new KnowledgeClauseDetailResponse.ChunkRef(
                                                ck.getId(),
                                                ck.getOrdinal(),
                                                ck.getStartOffset(),
                                                ck.getEndOffset()))
                        .toList());
    }

    private List<UUID> resolveSearchCampuses(
            AuthenticatedActor actor, UUID requestedCampusId, Map<UUID, CampusSnapshot> campusById) {
        if (actor.isDutyAdmin()) {
            if (requestedCampusId != null) {
                if (!actor.hasCampusGrant(requestedCampusId)) {
                    throw BizException.forbidden("当前管理员未获该校区的管理授权");
                }
                return List.of(requestedCampusId);
            }
            return actor.authorizedCampusIds().stream().sorted().toList();
        }
        if (actor.isResponder()) {
            if (requestedCampusId != null && !requestedCampusId.equals(actor.homeCampusId())) {
                throw BizException.forbidden("处置人员仅可检索本人所属校区的适用条款");
            }
            return List.of(actor.homeCampusId());
        }
        // STUDENT_STAFF: defaults to homeCampusId, can explicitly query another valid campus
        if (requestedCampusId != null) {
            if (!campusById.containsKey(requestedCampusId)) {
                throw BizException.validationError("指定的检索校区不存在");
            }
            return List.of(requestedCampusId);
        }
        return List.of(actor.homeCampusId());
    }

    private boolean canViewClause(
            AuthenticatedActor actor,
            KbVersionDO version,
            KbClauseVersionDO cv,
            List<UUID> versionCampuses,
            Instant now) {
        if (actor.isDutyAdmin()) {
            return KnowledgeFileDownloadAccessPolicy.isAllCampuses(version)
                    || versionCampuses.stream().anyMatch(actor::hasCampusGrant);
        }
        if (cv.getWithdrawnAt() != null) {
            return false;
        }
        if (!KnowledgeFileDownloadAccessPolicy.isActiveReadyAndValid(version, now)) {
            return false;
        }
        if (cv.getValidFrom() != null && cv.getValidFrom().isAfter(now)) {
            return false;
        }
        if (cv.getValidUntil() != null && !cv.getValidUntil().isAfter(now)) {
            return false;
        }
        if (actor.isResponder()) {
            return KnowledgeFileDownloadAccessPolicy.isAllCampuses(version)
                    || versionCampuses.contains(actor.homeCampusId());
        }
        // STUDENT_STAFF may view any currently active, ready, valid public clause
        return true;
    }

    private Map<UUID, CampusSnapshot> loadAllCampusMap() {
        return campusDirectoryService.listAllCampusSnapshots().stream()
                .collect(Collectors.toMap(CampusSnapshot::id, Function.identity()));
    }
}
