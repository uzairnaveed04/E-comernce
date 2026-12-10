package com.example.product.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app.opensearch")
public class OpenSearchProperties {

    private boolean enabled = true;
    private String uri = "http://localhost:9200";
    private String username = "";
    private String password = "";
    private String indexName = "products";
    private boolean failOnError = false;
}
