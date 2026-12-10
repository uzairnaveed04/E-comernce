package com.example.oder.client;

import com.example.oder.dto.ProductSummaryResponse;

public interface ProductServiceClient {

    ProductSummaryResponse getProductById(Long productId);

    ProductSummaryResponse reserveStock(Long productId, int quantity, String bearerToken);

    ProductSummaryResponse releaseStock(Long productId, int quantity, String bearerToken);
}
