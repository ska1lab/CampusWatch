package com.campuswatch.framework.common.file;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates simulated file uploads (knowledge base sources and evidence attachments)
 * against filename safety, size limits, allowlisted media types, and magic-byte signatures.
 */
public final class FileSecurityValidator {

    public static final long DEFAULT_MAX_BYTES = 10L * 1024 * 1024;
    public static final String CODE_FILE_NAME_INVALID = "FILE_NAME_INVALID";
    public static final String CODE_FILE_SIZE_INVALID = "FILE_SIZE_INVALID";
    public static final String CODE_FILE_TYPE_NOT_ALLOWED = "FILE_TYPE_NOT_ALLOWED";
    public static final String CODE_FILE_SIGNATURE_MISMATCH = "FILE_SIGNATURE_MISMATCH";

    private static final Pattern SAFE_FILENAME_PATTERN =
            Pattern.compile("^[A-Za-z0-9\\u4E00-\\u9FFF._ -]{1,120}$");

    private static final Map<String, Set<String>> ALLOWED_EXTENSIONS_BY_MIME = Map.of(
            "application/pdf", Set.of("pdf"),
            "text/plain", Set.of("txt"),
            "text/markdown", Set.of("md", "markdown"),
            "image/png", Set.of("png"),
            "image/jpeg", Set.of("jpg", "jpeg"),
            "image/webp", Set.of("webp"));

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PNG_MAGIC =
            new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG_MAGIC = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] RIFF_MAGIC = "RIFF".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] WEBP_MAGIC = "WEBP".getBytes(StandardCharsets.US_ASCII);

    private final long maxBytes;
    private final Set<String> allowedMediaTypes;

    public FileSecurityValidator() {
        this(DEFAULT_MAX_BYTES, ALLOWED_EXTENSIONS_BY_MIME.keySet());
    }

    public FileSecurityValidator(long maxBytes, Set<String> allowedMediaTypes) {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        if (allowedMediaTypes == null || allowedMediaTypes.isEmpty()) {
            throw new IllegalArgumentException("allowedMediaTypes must not be empty");
        }
        this.maxBytes = maxBytes;
        this.allowedMediaTypes = Set.copyOf(allowedMediaTypes);
    }

    public ValidatedFile validate(String originalFilename, String declaredMediaType, byte[] content) {
        String safeName = sanitizeFilename(originalFilename);
        String extension = extractExtension(safeName);
        String normalizedMime = normalizeMediaType(declaredMediaType);

        if (!allowedMediaTypes.contains(normalizedMime)
                || !ALLOWED_EXTENSIONS_BY_MIME.containsKey(normalizedMime)) {
            throw new FileValidationException(
                    CODE_FILE_TYPE_NOT_ALLOWED,
                    "Unsupported media type: " + declaredMediaType);
        }
        if (!ALLOWED_EXTENSIONS_BY_MIME.get(normalizedMime).contains(extension)) {
            throw new FileValidationException(
                    CODE_FILE_TYPE_NOT_ALLOWED,
                    "File extension ." + extension + " does not match media type " + normalizedMime);
        }
        if (content == null || content.length == 0) {
            throw new FileValidationException(CODE_FILE_SIZE_INVALID, "File content must not be empty");
        }
        if (content.length > maxBytes) {
            throw new FileValidationException(
                    CODE_FILE_SIZE_INVALID,
                    "File size " + content.length + " exceeds limit of " + maxBytes + " bytes");
        }

        verifyContentSignature(normalizedMime, content);
        return new ValidatedFile(safeName, normalizedMime, content.length, sha256Hex(content));
    }

    private static String sanitizeFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new FileValidationException(CODE_FILE_NAME_INVALID, "Filename must not be blank");
        }
        String trimmed = originalFilename.trim();
        if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains("..") || trimmed.indexOf('\0') >= 0) {
            throw new FileValidationException(
                    CODE_FILE_NAME_INVALID, "Filename contains illegal path traversal or separator characters");
        }
        if (!SAFE_FILENAME_PATTERN.matcher(trimmed).matches()) {
            throw new FileValidationException(
                    CODE_FILE_NAME_INVALID, "Filename contains unsupported characters or exceeds length limit");
        }
        return trimmed;
    }

    private static String extractExtension(String filename) {
        int dotIndex = filename.lastIndexOf('.');
        if (dotIndex <= 0 || dotIndex == filename.length() - 1) {
            throw new FileValidationException(CODE_FILE_NAME_INVALID, "Filename must include a valid extension");
        }
        return filename.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
    }

    private static String normalizeMediaType(String declaredMediaType) {
        if (declaredMediaType == null || declaredMediaType.isBlank()) {
            throw new FileValidationException(CODE_FILE_TYPE_NOT_ALLOWED, "Media type must not be blank");
        }
        int semicolonIndex = declaredMediaType.indexOf(';');
        String baseType = semicolonIndex >= 0 ? declaredMediaType.substring(0, semicolonIndex) : declaredMediaType;
        return baseType.trim().toLowerCase(Locale.ROOT);
    }

    private static void verifyContentSignature(String mediaType, byte[] content) {
        boolean matches = switch (mediaType) {
            case "application/pdf" -> startsWith(content, PDF_MAGIC, 0);
            case "image/png" -> startsWith(content, PNG_MAGIC, 0);
            case "image/jpeg" -> startsWith(content, JPEG_MAGIC, 0);
            case "image/webp" -> content.length >= 12
                    && startsWith(content, RIFF_MAGIC, 0)
                    && startsWith(content, WEBP_MAGIC, 8);
            case "text/plain", "text/markdown" -> isSafeUtf8Text(content);
            default -> false;
        };
        if (!matches) {
            throw new FileValidationException(
                    CODE_FILE_SIGNATURE_MISMATCH,
                    "File binary signature does not match declared media type " + mediaType);
        }
    }

    private static boolean startsWith(byte[] content, byte[] prefix, int offset) {
        if (content.length < offset + prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (content[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSafeUtf8Text(byte[] content) {
        try {
            String decoded = StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
            for (int i = 0; i < decoded.length(); i++) {
                char ch = decoded.charAt(i);
                if (ch == '\0' || (ch < 0x20 && ch != '\n' && ch != '\r' && ch != '\t')) {
                    return false;
                }
            }
            return true;
        } catch (CharacterCodingException ex) {
            return false;
        }
    }

    private static String sha256Hex(byte[] content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", ex);
        }
    }
}
