package com.example.Cart.dto;

import com.example.Cart.entity.Cart;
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
public class CartResponse {

    private Long cartId;
    private String userEmail;
    private List<CartItemResponse> items;
    private int totalItems;
    private BigDecimal totalAmount;
    private Instant updatedAt;

    public static CartResponse from(Cart cart) {
        List<CartItemResponse> itemResponses = cart.getItems().stream()
                .map(CartItemResponse::from)
                .toList();

        int totalItems = itemResponses.stream()
                .mapToInt(CartItemResponse::getQuantity)
                .sum();

        BigDecimal totalAmount = itemResponses.stream()
                .map(CartItemResponse::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return CartResponse.builder()
                .cartId(cart.getId())
                .userEmail(cart.getUserEmail())
                .items(itemResponses)
                .totalItems(totalItems)
                .totalAmount(totalAmount)
                .updatedAt(cart.getUpdatedAt())
                .build();
    }

    public static CartResponse empty(String userEmail) {
        return CartResponse.builder()
                .cartId(null)
                .userEmail(userEmail)
                .items(List.of())
                .totalItems(0)
                .totalAmount(BigDecimal.ZERO)
                .updatedAt(null)
                .build();
    }
}
