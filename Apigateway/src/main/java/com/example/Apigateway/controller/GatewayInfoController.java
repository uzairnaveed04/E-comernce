package com.example.Apigateway.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Exposes a lightweight discovery overview of all microservices connected through the API Gateway.
 */
@RestController
@RequestMapping("/api/gateway")
public class GatewayInfoController {

    @Value("${app.services.user-url:http://localhost:8080}")
    private String userServiceUrl;

    @Value("${app.services.product-url:http://localhost:8082}")
    private String productServiceUrl;

    @Value("${app.services.cart-url:http://localhost:8083}")
    private String cartServiceUrl;

    @Value("${app.services.order-url:http://localhost:8084}")
    private String orderServiceUrl;

    @Value("${app.services.payment-url:http://localhost:8085}")
    private String paymentServiceUrl;

    @GetMapping("/services")
    public Mono<Map<String, Object>> services() {
        Map<String, Object> services = new LinkedHashMap<>();
        services.put("user-service", Map.of("url", userServiceUrl, "paths", new String[]{"/api/auth/**", "/api/users/**"}));
        services.put("product-service", Map.of("url", productServiceUrl, "paths", new String[]{"/api/products/**", "/api/categories/**", "/uploads/**"}));
        services.put("cart-service", Map.of("url", cartServiceUrl, "paths", new String[]{"/api/cart/**"}));
        services.put("order-service", Map.of("url", orderServiceUrl, "paths", new String[]{"/api/orders/**"}));
        services.put("payment-service", Map.of("url", paymentServiceUrl, "paths", new String[]{"/api/payments/**"}));

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("gateway", "api-gateway");
        response.put("status", "UP");
        response.put("services", services);
        return Mono.just(response);
    }
}
