package com.example.payment.dto;

import com.example.payment.entity.PaymentMethod;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreatePaymentRequest {

    @NotNull(message = "orderId is required")
    @Positive(message = "orderId must be positive")
    private Long orderId;

    @NotNull(message = "paymentMethod is required")
    private PaymentMethod paymentMethod;

    @Pattern(regexp = "^[A-Za-z]{3}$", message = "currency must be a 3-letter ISO code")
    private String currency;

    @Size(max = 19, message = "cardNumber must not exceed 19 characters")
    private String cardNumber;

    @Size(max = 100, message = "upiId must not exceed 100 characters")
    private String upiId;

    @Size(max = 100, message = "idempotencyKey must not exceed 100 characters")
    private String idempotencyKey;

    private Boolean simulateFailure;
}
