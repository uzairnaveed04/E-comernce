package com.example.product.search;

import com.example.product.dto.ProductResponse;
import com.example.product.dto.ProductSuggestionResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * OpenSearch document representation for products.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductDocument {

    private Long id;
    private String name;
    private String description;
    private BigDecimal price;
    private String brand;
    private Integer stockQuantity;
    private String imageUrl;
    private Long categoryId;
    private String categoryName;
    private Instant createdAt;
    private Instant updatedAt;

    public static ProductDocument from(ProductResponse product) {
        return ProductDocument.builder()
                .id(product.getId())
                .name(product.getName())
                .description(product.getDescription())
                .price(product.getPrice())
                .brand(product.getBrand())
                .stockQuantity(product.getStockQuantity())
                .imageUrl(product.getImageUrl())
                .categoryId(product.getCategoryId())
                .categoryName(product.getCategoryName())
                .createdAt(product.getCreatedAt())
                .updatedAt(product.getUpdatedAt())
                .build();
    }

    public ProductResponse toProductResponse() {
        return ProductResponse.builder()
                .id(id)
                .name(name)
                .description(description)
                .price(price)
                .brand(brand)
                .stockQuantity(stockQuantity)
                .imageUrl(imageUrl)
                .categoryId(categoryId)
                .categoryName(categoryName)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }

    public ProductSuggestionResponse toSuggestionResponse() {
        return ProductSuggestionResponse.builder()
                .id(id)
                .name(name)
                .brand(brand)
                .categoryName(categoryName)
                .price(price)
                .imageUrl(imageUrl)
                .build();
    }
}
