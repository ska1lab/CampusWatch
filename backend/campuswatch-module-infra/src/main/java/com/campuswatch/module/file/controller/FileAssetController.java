package com.campuswatch.module.file.controller;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.module.file.controller.vo.FileAssetResponse;
import com.campuswatch.module.file.service.FileAssetService;
import com.campuswatch.module.file.service.FileDownloadPayload;
import com.campuswatch.module.file.service.FileUploadResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/files")
public class FileAssetController {

    private final FileAssetService fileAssetService;

    public FileAssetController(FileAssetService fileAssetService) {
        this.fileAssetService = fileAssetService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<FileAssetResponse> uploadFile(
            @CurrentActor AuthenticatedActor actor,
            @RequestPart("file") MultipartFile file,
            @RequestParam("purpose") String purpose,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw BizException.validationError("读取上传文件内容失败");
        }
        FileUploadResult result =
                fileAssetService.uploadFile(
                        actor,
                        purpose,
                        file.getOriginalFilename(),
                        file.getContentType(),
                        bytes,
                        idempotencyKey);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.response());
    }

    @GetMapping("/{fileId}")
    public ResponseEntity<byte[]> downloadFile(
            @CurrentActor AuthenticatedActor actor, @PathVariable("fileId") UUID fileId) {
        FileDownloadPayload payload = fileAssetService.downloadFile(actor, fileId);
        ContentDisposition disposition =
                ContentDisposition.attachment()
                        .filename(payload.metadata().originalFilename(), StandardCharsets.UTF_8)
                        .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, payload.metadata().mediaType())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.ETAG, "\"" + payload.metadata().digest() + "\"")
                .body(payload.content());
    }
}
