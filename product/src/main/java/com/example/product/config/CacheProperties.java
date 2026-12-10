package com.example.product.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.cache")
public class CacheProperties {

    private long productTtlMinutes = 10;
    private long listingTtlMinutes = 5;
    private long categoryTtlMinutes = 30;
}
