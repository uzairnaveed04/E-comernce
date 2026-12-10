package com.example.oder.dto;

import com.example.oder.entity.Order;
import com.example.oder.entity.OrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderResponse {

    private Long id;
    private String orderNumber;
    private String userEmail;
    private OrderStatus status;
    private List<OrderItemResponse> items;
    private int totalItems;
    private BigDecimal totalAmount;
    private String shippingAddress;
    private String notes;
    private Instant createdAt;
    private Instant updatedAt;

    public static OrderResponse from(Order order) {
        List<OrderItemResponse> itemResponses = order.getItems().stream()
                .map(OrderItemResponse::from)
                .toList();

        int totalItems = itemResponses.stream()
                .mapToInt(OrderItemResponse::getQuantity)
                .sum();

        return OrderResponse.builder()
                .id(order.getId())
                .orderNumber(order.getOrderNumber())
                .userEmail(order.getUserEmail())
                .status(order.getStatus())
                .items(itemResponses)
                .totalItems(totalItems)
                .totalAmount(order.getTotalAmount())
                .shippingAddress(order.getShippingAddress())
                .notes(order.getNotes())
                .createdAt(order.getCreatedAt())
                .updatedAt(order.getUpdatedAt())
                .build();
    }
}
