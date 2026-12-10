package com.example.product.service;

import com.example.product.config.StorageProperties;
import com.example.product.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;

/**
 * Handles local storage and validation for uploaded product images.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileStorageService {

    private static final String PUBLIC_URL_PREFIX = "/uploads/products/";
    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.of(
            "image/jpeg", ".jpg",
            "image/jpg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "image/gif", ".gif"
    );

    private final StorageProperties storageProperties;

    public String storeProductImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Image file must not be empty");
        }

        String contentType = file.getContentType();
        if (!StringUtils.hasText(contentType) || !ALLOWED_CONTENT_TYPES.containsKey(contentType.toLowerCase())) {
            throw new BadRequestException("Unsupported image format. Allowed types: JPEG, PNG, WEBP, GIF");
        }

        String extension = ALLOWED_CONTENT_TYPES.get(contentType.toLowerCase());
        String filename = UUID.randomUUID() + extension;

        Path uploadRoot = Paths.get(storageProperties.getUploadDir()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(uploadRoot);
            Path target = uploadRoot.resolve(filename).normalize();
            if (!target.startsWith(uploadRoot)) {
                throw new BadRequestException("Invalid target file path");
            }
            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return PUBLIC_URL_PREFIX + filename;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to store product image", ex);
        }
    }

    public void deleteLocalImageIfExists(String imageUrl) {
        if (!StringUtils.hasText(imageUrl) || !imageUrl.startsWith(PUBLIC_URL_PREFIX)) {
            return;
        }
        String filename = imageUrl.substring(PUBLIC_URL_PREFIX.length());
        if (filename.contains("/") || filename.contains("\\") || filename.contains("..")) {
            return;
        }
        Path uploadRoot = Paths.get(storageProperties.getUploadDir()).toAbsolutePath().normalize();
        Path target = uploadRoot.resolve(filename).normalize();
        if (target.startsWith(uploadRoot)) {
            try {
                Files.deleteIfExists(target);
            } catch (IOException ex) {
                log.warn("Could not delete previous product image {}: {}", target, ex.getMessage());
            }
        }
    }
}
