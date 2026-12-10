package com.example.oder.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.cart-service")
public class CartServiceProperties {

    private String baseUrl = "http://localhost:8083";
    private int connectTimeoutMs = 3000;
    private int readTimeoutMs = 5000;
}
