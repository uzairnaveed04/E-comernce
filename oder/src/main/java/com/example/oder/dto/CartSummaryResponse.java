package com.example.oder.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CartSummaryResponse {

    private Long cartId;
    private String userEmail;
    private List<CartItemSummaryResponse> items;
    private int totalItems;
    private BigDecimal totalAmount;
}
