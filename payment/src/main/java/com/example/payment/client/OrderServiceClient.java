package com.example.payment.client;

import com.example.payment.dto.OrderSummaryResponse;

public interface OrderServiceClient {

    OrderSummaryResponse getOrderById(Long orderId, String bearerToken);

    boolean updateOrderStatus(Long orderId, String status);

    boolean cancelOrder(Long orderId, String bearerToken);
}
