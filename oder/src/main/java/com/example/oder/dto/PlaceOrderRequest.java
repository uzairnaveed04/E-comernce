package com.example.oder.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PlaceOrderRequest {

    @NotBlank(message = "shippingAddress is required")
    @Size(max = 500, message = "shippingAddress must be at most 500 characters")
    private String shippingAddress;

    @Size(max = 500, message = "notes must be at most 500 characters")
    private String notes;

    /**
     * Optional explicit items; when null or empty, items are checked out from Cart Service.
     */
    private List<@Valid OrderItemRequest> items;
}
