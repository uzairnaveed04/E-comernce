package com.example.product.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.storage")
public class StorageProperties {

    /**
     * Local directory for uploaded product images.
     */
    private String uploadDir = "uploads/products";
}
