package com.campuswatch.module.file.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.file.FileSecurityValidator;
import com.campuswatch.framework.common.file.ValidatedFile;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.file.controller.vo.FileAssetResponse;
import com.campuswatch.module.file.dal.FileAssetMapper;
import com.campuswatch.module.file.dal.dataobject.FileAssetContentDO;
import com.campuswatch.module.file.dal.dataobject.FileAssetDO;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Controlled file staging and relationship-authorized download service shared across S03–S10.
 */
@Service
public class FileAssetService {

    public static final String OPERATION_UPLOAD_FILE = "UPLOAD_FILE";
    public static final String VALIDATION_STATUS_PASSED = "PASSED";

    private static final FileSecurityValidator KNOWLEDGE_VALIDATOR =
            new FileSecurityValidator(
                    FileSecurityValidator.DEFAULT_MAX_BYTES,
                    Set.of("text/markdown", "text/plain", "application/pdf"));

    private static final FileSecurityValidator DEFAULT_VALIDATOR = new FileSecurityValidator();

    private final FileAssetMapper fileAssetMapper;
    private final IdentityAuthorizationService authorizationService;
    private final CommandReceiptService commandReceiptService;
    private final List<FileDownloadAccessPolicy> accessPolicies;
    private final Clock clock;

    public FileAssetService(
            FileAssetMapper fileAssetMapper,
            IdentityAuthorizationService authorizationService,
            CommandReceiptService commandReceiptService,
            List<FileDownloadAccessPolicy> accessPolicies,
            Clock clock) {
        this.fileAssetMapper = fileAssetMapper;
        this.authorizationService = authorizationService;
        this.commandReceiptService = commandReceiptService;
        this.accessPolicies = accessPolicies == null ? List.of() : List.copyOf(accessPolicies);
        this.clock = clock;
    }

    @Transactional
    public FileUploadResult uploadFile(
            AuthenticatedActor actor,
            String rawPurpose,
            String originalFilename,
            String declaredMediaType,
            byte[] content,
            String idempotencyKey) {
        FilePurpose purpose = parsePurpose(rawPurpose);
        enforceUploadRole(actor, purpose);

        FileSecurityValidator validator =
                purpose == FilePurpose.KNOWLEDGE_SOURCE ? KNOWLEDGE_VALIDATOR : DEFAULT_VALIDATOR;
        ValidatedFile validated = validator.validate(originalFilename, declaredMediaType, content);

        String trimmedKey = normalizeIdempotencyKey(idempotencyKey);
        String requestDigest =
                sha256Hex(
                        purpose.name()
                                + "|"
                                + validated.sanitizedFilename()
                                + "|"
                                + validated.mediaType()
                                + "|"
                                + validated.sha256Digest());

        if (trimmedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OPERATION_UPLOAD_FILE, trimmedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT,
                            "同一 Idempotency-Key 已用于不同的文件上传内容");
                }
                FileAssetDO existingAsset = fileAssetMapper.selectById(receipt.resultRef());
                if (existingAsset == null) {
                    throw BizException.notFound("幂等回执对应的文件已不存在");
                }
                return new FileUploadResult(toResponse(toSnapshot(existingAsset)), true);
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID fileId = UUID.randomUUID();

        FileAssetDO assetDO = new FileAssetDO();
        assetDO.setId(fileId);
        assetDO.setUploaderId(actor.accountId());
        assetDO.setPurpose(purpose.name());
        assetDO.setOriginalFilename(validated.sanitizedFilename());
        assetDO.setStorageRef("db://file_asset_content/" + fileId);
        assetDO.setMediaType(validated.mediaType());
        assetDO.setSize(validated.sizeBytes());
        assetDO.setDigest(validated.sha256Digest());
        assetDO.setValidationStatus(VALIDATION_STATUS_PASSED);
        assetDO.setCreatedAt(now);
        fileAssetMapper.insertFileAsset(assetDO);

        FileAssetContentDO contentDO = new FileAssetContentDO();
        contentDO.setFileId(fileId);
        contentDO.setContent(content.clone());
        fileAssetMapper.insertFileContent(contentDO);

        if (trimmedKey != null) {
            String summaryJson =
                    "{\"fileId\":\""
                            + fileId
                            + "\",\"purpose\":\""
                            + purpose.name()
                            + "\",\"digest\":\""
                            + validated.sha256Digest()
                            + "\"}";
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OPERATION_UPLOAD_FILE,
                    trimmedKey,
                    requestDigest,
                    null,
                    fileId,
                    summaryJson,
                    now);
        }

        return new FileUploadResult(toResponse(toSnapshot(assetDO)), false);
    }

    public FileDownloadPayload downloadFile(AuthenticatedActor actor, UUID fileId) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        FileAssetDO assetDO = fileAssetMapper.selectById(fileId);
        if (assetDO == null || !VALIDATION_STATUS_PASSED.equals(assetDO.getValidationStatus())) {
            throw BizException.notFound("文件不存在或无权访问");
        }
        FileAssetSnapshot snapshot = toSnapshot(assetDO);

        boolean allowed = actor.accountId().equals(snapshot.uploaderId());
        if (!allowed) {
            for (FileDownloadAccessPolicy policy : accessPolicies) {
                if (policy.supports(snapshot.purpose()) && policy.canDownload(actor, snapshot)) {
                    allowed = true;
                    break;
                }
            }
        }
        if (!allowed) {
            throw BizException.notFound("文件不存在或无权访问");
        }

        FileAssetContentDO contentDO = fileAssetMapper.selectContentByFileId(fileId);
        if (contentDO == null || contentDO.getContent() == null) {
            throw BizException.notFound("文件内容不存在");
        }
        return new FileDownloadPayload(snapshot, contentDO.getContent());
    }

    public Optional<FileAssetSnapshot> findSnapshot(UUID fileId) {
        if (fileId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(fileAssetMapper.selectById(fileId)).map(FileAssetService::toSnapshot);
    }

    public byte[] loadContentBytes(UUID fileId) {
        FileAssetContentDO contentDO = fileAssetMapper.selectContentByFileId(fileId);
        if (contentDO == null || contentDO.getContent() == null) {
            throw BizException.notFound("文件内容不存在");
        }
        return contentDO.getContent();
    }

    private void enforceUploadRole(AuthenticatedActor actor, FilePurpose purpose) {
        switch (purpose) {
            case KNOWLEDGE_SOURCE, VERIFICATION_EVIDENCE ->
                    authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
            case REPORT_ATTACHMENT ->
                    authorizationService.requireRole(
                            actor, ActorRole.STUDENT_STAFF, ActorRole.DUTY_ADMIN);
            case FEEDBACK_ATTACHMENT ->
                    authorizationService.requireRole(
                            actor, ActorRole.RESPONDER, ActorRole.DUTY_ADMIN);
        }
    }

    private static FilePurpose parsePurpose(String rawPurpose) {
        if (rawPurpose == null || rawPurpose.isBlank()) {
            throw BizException.validationError("文件用途 purpose 不能为空");
        }
        try {
            return FilePurpose.valueOf(rawPurpose.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw BizException.validationError("不支持的文件用途: " + rawPurpose);
        }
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

    private static FileAssetSnapshot toSnapshot(FileAssetDO row) {
        return new FileAssetSnapshot(
                row.getId(),
                row.getUploaderId(),
                FilePurpose.valueOf(row.getPurpose()),
                row.getOriginalFilename(),
                row.getMediaType(),
                row.getSize(),
                row.getDigest(),
                row.getValidationStatus(),
                row.getCreatedAt());
    }

    private static FileAssetResponse toResponse(FileAssetSnapshot snapshot) {
        return new FileAssetResponse(
                snapshot.fileId(),
                snapshot.uploaderId(),
                snapshot.purpose().name(),
                snapshot.originalFilename(),
                snapshot.mediaType(),
                snapshot.size(),
                snapshot.digest(),
                snapshot.validationStatus(),
                snapshot.createdAt());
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
