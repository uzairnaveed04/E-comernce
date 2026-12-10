package com.example.payment.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.order-service")
public class OrderServiceProperties {

    private String baseUrl = "http://localhost:8084";
    private int connectTimeoutMs = 3000;
    private int readTimeoutMs = 5000;
}
