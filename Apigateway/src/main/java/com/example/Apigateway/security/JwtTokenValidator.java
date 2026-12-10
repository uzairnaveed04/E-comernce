package com.example.Apigateway.security;

import com.example.Apigateway.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates HMAC JWT tokens issued by user-service using the shared JWT secret.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtTokenValidator {

    private final JwtProperties jwtProperties;
    private SecretKey signingKey;

    @PostConstruct
    void init() {
        String secret = jwtProperties.getSecret() != null ? jwtProperties.getSecret().trim() : "";
        byte[] keyBytes = jwtProperties.isSecretBase64()
                ? Decoders.BASE64.decode(secret)
                : secret.getBytes(StandardCharsets.UTF_8);
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
    }

    public TokenPayload parseAndValidate(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            String subject = claims.getSubject();
            if (!StringUtils.hasText(subject)) {
                return null;
            }
            List<String> roles = extractRoles(claims);
            return new TokenPayload(subject, roles);
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("JWT validation failed: {}", ex.getMessage());
            return null;
        }
    }

    private List<String> extractRoles(Claims claims) {
        Set<String> normalized = new LinkedHashSet<>();
        collectRoles(claims.get("roles"), normalized);
        collectRoles(claims.get("role"), normalized);
        collectRoles(claims.get("authorities"), normalized);
        if (normalized.isEmpty()) {
            normalized.add("ROLE_USER");
        }
        return List.copyOf(normalized);
    }

    private void collectRoles(Object claimValue, Set<String> target) {
        if (claimValue == null) {
            return;
        }
        if (claimValue instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (item instanceof Map<?, ?> map) {
                    Object roleObj = map.get("authority");
                    if (roleObj == null) {
                        roleObj = map.get("role");
                    }
                    if (roleObj == null) {
                        roleObj = map.get("name");
                    }
                    if (roleObj != null) {
                        addNormalizedRole(roleObj.toString(), target);
                    }
                } else if (item != null) {
                    addNormalizedRole(item.toString(), target);
                }
            }
            return;
        }
        if (claimValue instanceof String raw) {
            Arrays.stream(raw.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .forEach(s -> addNormalizedRole(s, target));
        }
    }

    private void addNormalizedRole(String rawRole, Set<String> target) {
        String upper = rawRole.trim().toUpperCase();
        if (!upper.isEmpty()) {
            target.add(upper.startsWith("ROLE_") ? upper : "ROLE_" + upper);
        }
    }

    public record TokenPayload(String subject, List<String> roles) {
    }
}
