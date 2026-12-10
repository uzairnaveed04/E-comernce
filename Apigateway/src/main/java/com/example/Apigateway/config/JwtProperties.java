package com.example.Apigateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {

    /**
     * Shared HMAC secret matching user-service JWT_SECRET.
     */
    private String secret = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";

    /**
     * Set true when JWT_SECRET is Base64-encoded in user-service.
     */
    private boolean secretBase64 = true;
}
