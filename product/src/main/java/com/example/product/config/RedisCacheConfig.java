package com.example.product.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.time.Duration;
import java.util.Map;

/**
 * Configures Redis-backed Spring Cache with JSON serialization and per-cache TTLs.
 */
@Configuration
@ConditionalOnProperty(name = "spring.cache.type", havingValue = "redis", matchIfMissing = true)
public class RedisCacheConfig {

    @Bean
    public RedisCacheManager cacheManager(
            RedisConnectionFactory connectionFactory,
            CacheProperties cacheProperties
    ) {
        RedisCacheConfiguration baseConfig = RedisCacheConfiguration.defaultCacheConfig()
                .disableCachingNullValues()
                .serializeKeysWith(
                        RedisSerializationContext.SerializationPair.fromSerializer(RedisSerializer.string())
                )
                .serializeValuesWith(
                        RedisSerializationContext.SerializationPair.fromSerializer(RedisSerializer.json())
                );

        Map<String, RedisCacheConfiguration> cacheConfigs = Map.of(
                CacheNames.PRODUCT_BY_ID,
                baseConfig.entryTtl(Duration.ofMinutes(cacheProperties.getProductTtlMinutes())),
                CacheNames.PRODUCT_LISTINGS,
                baseConfig.entryTtl(Duration.ofMinutes(cacheProperties.getListingTtlMinutes())),
                CacheNames.CATEGORIES,
                baseConfig.entryTtl(Duration.ofMinutes(cacheProperties.getCategoryTtlMinutes())),
                CacheNames.CATEGORY_BY_ID,
                baseConfig.entryTtl(Duration.ofMinutes(cacheProperties.getCategoryTtlMinutes()))
        );

        return RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(baseConfig.entryTtl(Duration.ofMinutes(cacheProperties.getProductTtlMinutes())))
                .withInitialCacheConfigurations(cacheConfigs)
                .build();
    }
}
