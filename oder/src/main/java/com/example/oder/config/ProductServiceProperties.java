package com.example.oder.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.product-service")
public class ProductServiceProperties {

    private String baseUrl = "http://localhost:8082";
    private int connectTimeoutMs = 3000;
    private int readTimeoutMs = 5000;
}
