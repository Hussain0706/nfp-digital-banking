package com.meridian.bank.account.service;

import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.UUID;

@Service
public class KycStorageService {

    public static final long MAX_BYTES = 2L * 1024 * 1024;
    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "application/pdf", ".pdf"
    );

    private final Path rootDir;

    public KycStorageService(@Value("${app.storage.kyc-dir:./uploads/kyc}") String kycDir) {
        this.rootDir = Paths.get(kycDir).toAbsolutePath().normalize();
    }

    public record StoredFile(String storedFilename, String normalizedContentType, long sizeBytes) {
    }

    public StoredFile store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BankException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_FILE_UPLOAD, "Select a file to upload.");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BankException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_FILE_UPLOAD, "File must be 2 MB or smaller.");
        }

        String contentType = file.getContentType();
        String extension = contentType != null ? ALLOWED_CONTENT_TYPES.get(contentType.toLowerCase()) : null;
        if (extension == null) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_FILE_UPLOAD,
                    "Only JPG, PNG, and PDF files are permitted."
            );
        }

        try {
            byte[] bytes = file.getBytes();
            if (!matchesMagicBytes(bytes, contentType.toLowerCase())) {
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.INVALID_FILE_UPLOAD,
                        "File contents do not match the declared JPG, PNG, or PDF format."
                );
            }

            Files.createDirectories(rootDir);
            String storedFilename = UUID.randomUUID() + extension;
            Path target = rootDir.resolve(storedFilename).normalize();
            if (!target.startsWith(rootDir)) {
                throw new BankException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_FILE_UPLOAD, "Invalid storage path.");
            }
            Files.write(target, bytes);
            return new StoredFile(storedFilename, contentType.toLowerCase(), bytes.length);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to store KYC document", ex);
        }
    }

    public Resource loadAsResource(String storedFilename) {
        Path filePath = rootDir.resolve(storedFilename).normalize();
        if (!filePath.startsWith(rootDir) || !Files.exists(filePath)) {
            throw new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Document file not found.");
        }
        try {
            return new UrlResource(filePath.toUri());
        } catch (MalformedURLException ex) {
            throw new IllegalStateException("Invalid file URI", ex);
        }
    }

    // Checks binary file headers so executable or text files renamed to .jpg/.pdf are rejected.
    private boolean matchesMagicBytes(byte[] bytes, String contentType) {
        if (bytes.length < 4) {
            return false;
        }
        return switch (contentType) {
            case "image/jpeg" -> (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
            case "image/png" -> (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47;
            case "application/pdf" -> bytes[0] == 0x25 && bytes[1] == 0x50 && bytes[2] == 0x44 && bytes[3] == 0x46;
            default -> false;
        };
    }
}
