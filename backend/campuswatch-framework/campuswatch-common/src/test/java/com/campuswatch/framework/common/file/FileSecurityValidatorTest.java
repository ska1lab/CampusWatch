package com.campuswatch.framework.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class FileSecurityValidatorTest {

    private final FileSecurityValidator validator = new FileSecurityValidator();

    @Test
    void acceptsValidPdfWithMatchingSignature() {
        byte[] pdfBytes = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n".getBytes(StandardCharsets.US_ASCII);

        ValidatedFile validated =
                validator.validate("flood-emergency-plan.pdf", "application/pdf", pdfBytes);

        assertThat(validated.sanitizedFilename()).isEqualTo("flood-emergency-plan.pdf");
        assertThat(validated.mediaType()).isEqualTo("application/pdf");
        assertThat(validated.sizeBytes()).isEqualTo(pdfBytes.length);
        assertThat(validated.sha256Digest()).hasSize(64);
    }

    @Test
    void acceptsValidPngJpegWebpAndUtf8Markdown() {
        byte[] pngBytes = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00};
        byte[] jpgBytes = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        byte[] webpBytes = "RIFF1234WEBP".getBytes(StandardCharsets.US_ASCII);
        byte[] mdBytes = "# 校园防汛应急预案\n第一条：东门积水处理\n".getBytes(StandardCharsets.UTF_8);

        assertThat(validator.validate("photo.png", "image/png", pngBytes).mediaType()).isEqualTo("image/png");
        assertThat(validator.validate("photo.jpg", "image/jpeg", jpgBytes).mediaType()).isEqualTo("image/jpeg");
        assertThat(validator.validate("photo.webp", "image/webp", webpBytes).mediaType()).isEqualTo("image/webp");
        assertThat(validator.validate("应急预案.md", "text/markdown; charset=utf-8", mdBytes).mediaType())
                .isEqualTo("text/markdown");
    }

    @Test
    void rejectsPathTraversalAndUnsafeFilenames() {
        byte[] txtBytes = "safe".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> validator.validate("../secret.txt", "text/plain", txtBytes))
                .isInstanceOf(FileValidationException.class)
                .extracting("code")
                .isEqualTo(FileSecurityValidator.CODE_FILE_NAME_INVALID);

        assertThatThrownBy(() -> validator.validate("sub/file.txt", "text/plain", txtBytes))
                .isInstanceOf(FileValidationException.class)
                .extracting("code")
                .isEqualTo(FileSecurityValidator.CODE_FILE_NAME_INVALID);

        assertThatThrownBy(() -> validator.validate("noext", "text/plain", txtBytes))
                .isInstanceOf(FileValidationException.class)
                .extracting("code")
                .isEqualTo(FileSecurityValidator.CODE_FILE_NAME_INVALID);
    }

    @Test
    void rejectsMagicByteSpoofingAndExtensionMismatch() {
        byte[] fakePng = "%PDF-1.7 fake content".getBytes(StandardCharsets.US_ASCII);

        assertThatThrownBy(() -> validator.validate("spoofed.png", "image/png", fakePng))
                .isInstanceOf(FileValidationException.class)
                .extracting("code")
                .isEqualTo(FileSecurityValidator.CODE_FILE_SIGNATURE_MISMATCH);

        assertThatThrownBy(() -> validator.validate("plan.exe", "application/octet-stream", fakePng))
                .isInstanceOf(FileValidationException.class)
                .extracting("code")
                .isEqualTo(FileSecurityValidator.CODE_FILE_TYPE_NOT_ALLOWED);

        assertThatThrownBy(() -> validator.validate("plan.pdf", "image/png", fakePng))
                .isInstanceOf(FileValidationException.class)
                .extracting("code")
                .isEqualTo(FileSecurityValidator.CODE_FILE_TYPE_NOT_ALLOWED);
    }

    @Test
    void rejectsBinaryContentClaimingToBePlainTextAndOversizedFiles() {
        byte[] binaryWithNul = new byte[] {0x41, 0x00, 0x42};
        assertThatThrownBy(() -> validator.validate("bad.txt", "text/plain", binaryWithNul))
                .isInstanceOf(FileValidationException.class)
                .extracting("code")
                .isEqualTo(FileSecurityValidator.CODE_FILE_SIGNATURE_MISMATCH);

        FileSecurityValidator smallValidator =
                new FileSecurityValidator(4, java.util.Set.of("text/plain"));
        byte[] fiveBytes = "12345".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> smallValidator.validate("big.txt", "text/plain", fiveBytes))
                .isInstanceOf(FileValidationException.class)
                .extracting("code")
                .isEqualTo(FileSecurityValidator.CODE_FILE_SIZE_INVALID);
    }
}
