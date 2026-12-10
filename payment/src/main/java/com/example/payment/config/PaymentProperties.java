package com.example.payment.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.payment")
public class PaymentProperties {

    private String defaultCurrency = "USD";
    private long serviceTokenTtlSeconds = 60;
}
