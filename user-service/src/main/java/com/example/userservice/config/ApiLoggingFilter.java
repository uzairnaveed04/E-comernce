
package com.example.userservice.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiLoggingFilter extends OncePerRequestFilter {

    private static final Logger log =
            LoggerFactory.getLogger(ApiLoggingFilter.class);

    private static final int MAX_BODY_SIZE = 10240;

    private final ObjectMapper objectMapper;

    public ApiLoggingFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        ContentCachingRequestWrapper wrappedRequest =
                new ContentCachingRequestWrapper(request, MAX_BODY_SIZE);

        ContentCachingResponseWrapper wrappedResponse =
                new ContentCachingResponseWrapper(response);

        long startTime = System.currentTimeMillis();

        try {
            filterChain.doFilter(wrappedRequest, wrappedResponse);

        } finally {

            long duration = System.currentTimeMillis() - startTime;

            String requestBody = getSafeBody(
                    wrappedRequest.getContentAsByteArray(),
                    wrappedRequest.getContentType()
            );

            String responseBody = getSafeBody(
                    wrappedResponse.getContentAsByteArray(),
                    wrappedResponse.getContentType()
            );

            log.info(
                    "API_REQUEST method={} path={} status={} durationMs={} requestBody={} responseBody={}",
                    request.getMethod(),
                    request.getRequestURI(),
                    wrappedResponse.getStatus(),
                    duration,
                    requestBody,
                    responseBody
            );

            wrappedResponse.copyBodyToResponse();
        }
    }

    private String getSafeBody(byte[] content, String contentType) {

        if (content == null || content.length == 0) {
            return "[empty]";
        }

        if (contentType == null ||
                !contentType.toLowerCase().contains("application/json")) {
            return "[non-JSON body omitted]";
        }

        try {
            JsonNode json = objectMapper.readTree(content);

            if (json == null) {
                return "[empty]";
            }

            redactSensitiveFields(json);

            String result = objectMapper.writeValueAsString(json);

            if (result.length() > 4000) {
                return result.substring(0, 4000) + "...[truncated]";
            }

            return result;

        } catch (Exception ex) {
            return "[body could not be parsed]";
        }
    }

    private void redactSensitiveFields(JsonNode node) {

        if (node.isObject()) {

            ObjectNode objectNode = (ObjectNode) node;

            objectNode.fieldNames().forEachRemaining(field -> {

                String key = field.toLowerCase();

                if (key.contains("password")
                        || key.contains("token")
                        || key.contains("secret")
                        || key.contains("authorization")
                        || key.contains("cookie")
                        || key.contains("otp")) {

                    objectNode.put(field, "[REDACTED]");

                } else {
                    redactSensitiveFields(objectNode.get(field));
                }
            });

        } else if (node.isArray()) {

            for (JsonNode child : node) {
                redactSensitiveFields(child);
            }
        }
    }
}
