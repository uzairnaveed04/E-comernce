package com.example.product.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSuggestionResponse {

    private Long id;
    private String name;
    private String brand;
    private String categoryName;
    private BigDecimal price;
    private String imageUrl;
}
