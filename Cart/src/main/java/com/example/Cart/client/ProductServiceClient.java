package com.example.Cart.client;

import com.example.Cart.dto.ProductSummaryResponse;

public interface ProductServiceClient {

    ProductSummaryResponse getProductById(Long productId);
}
