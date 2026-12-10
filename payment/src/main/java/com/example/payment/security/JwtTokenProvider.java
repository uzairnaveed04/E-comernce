package com.example.payment.security;

import com.example.payment.config.JwtProperties;
import com.example.payment.config.PaymentProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates HS384/HMAC JWT tokens issued by user-service using the shared JWT_SECRET,
 * and signs short-lived internal service tokens for Order Service status updates.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    private final JwtProperties jwtProperties;
    private final PaymentProperties paymentProperties;
    private SecretKey signingKey;

    @PostConstruct
    void init() {
        String secret = jwtProperties.getSecret() != null ? jwtProperties.getSecret().trim() : "";
        byte[] keyBytes = jwtProperties.isSecretBase64()
                ? Decoders.BASE64.decode(secret)
                : secret.getBytes(StandardCharsets.UTF_8);
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
    }

    public boolean validateToken(String token) {
        try {
            Claims claims = parseClaims(token);
            return StringUtils.hasText(claims.getSubject());
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("Invalid JWT token: {}", ex.getMessage());
            return false;
        }
    }

    public Authentication getAuthentication(String token) {
        Claims claims = parseClaims(token);
        String subject = claims.getSubject();
        List<GrantedAuthority> authorities = extractAuthorities(claims);
        return new UsernamePasswordAuthenticationToken(subject, token, authorities);
    }

    /**
     * Generates a short-lived service JWT with ADMIN role for internal status sync calls to Order Service.
     */
    public String generateServiceToken() {
        Instant now = Instant.now();
        long ttl = Math.max(10L, paymentProperties.getServiceTokenTtlSeconds());
        return Jwts.builder()
                .subject("payment-service")
                .claim("roles", List.of("ADMIN"))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttl)))
                .signWith(signingKey, Jwts.SIG.HS384)
                .compact();
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private List<GrantedAuthority> extractAuthorities(Claims claims) {
        Set<String> normalizedRoles = new LinkedHashSet<>();

        collectRoles(claims.get("roles"), normalizedRoles);
        collectRoles(claims.get("role"), normalizedRoles);
        collectRoles(claims.get("authorities"), normalizedRoles);

        if (normalizedRoles.isEmpty()) {
            normalizedRoles.add("ROLE_USER");
        }

        List<GrantedAuthority> authorities = new ArrayList<>(normalizedRoles.size());
        for (String role : normalizedRoles) {
            authorities.add(new SimpleGrantedAuthority(role));
        }
        return authorities;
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
        if (upper.isEmpty()) {
            return;
        }
        target.add(upper.startsWith("ROLE_") ? upper : "ROLE_" + upper);
    }
}
