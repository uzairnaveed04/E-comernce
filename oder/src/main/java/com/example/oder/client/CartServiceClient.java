package com.example.oder.client;

import com.example.oder.dto.CartSummaryResponse;

public interface CartServiceClient {

    CartSummaryResponse getCart(String bearerToken);

    void clearCart(String bearerToken);
}
