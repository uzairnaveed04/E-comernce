package com.example.payment.gateway;

import com.example.payment.entity.PaymentMethod;

import java.math.BigDecimal;

public interface PaymentGateway {

    GatewayResult charge(
            String paymentReference,
            BigDecimal amount,
            String currency,
            PaymentMethod method,
            String cardLast4,
            boolean simulateFailure
    );

    GatewayResult refund(
            String paymentReference,
            String providerTransactionId,
            BigDecimal amount,
            String currency
    );

    record GatewayResult(boolean succeeded, String providerTransactionId, String failureReason) {
    }
}
