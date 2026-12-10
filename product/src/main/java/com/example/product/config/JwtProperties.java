package com.example.product.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {

    /**
     * Shared HMAC secret matching user-service JWT_SECRET.
     */
    private String secret = "dev-secret-key-change-me-in-production-at-least-32-bytes";

    /**
     * Set true if JWT_SECRET is Base64-encoded in user-service.
     */
    private boolean secretBase64 = false;
}
