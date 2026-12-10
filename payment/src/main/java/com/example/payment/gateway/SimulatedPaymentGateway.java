package com.example.payment.gateway;

import com.example.payment.entity.PaymentMethod;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Simulated payment gateway supporting success, test failure simulation, and refunds.
 */
@Component
public class SimulatedPaymentGateway implements PaymentGateway {

    @Override
    public GatewayResult charge(
            String paymentReference,
            BigDecimal amount,
            String currency,
            PaymentMethod method,
            String cardLast4,
            boolean simulateFailure
    ) {
        if (simulateFailure || "0000".equals(cardLast4)) {
            return new GatewayResult(
                    false,
                    null,
                    "Payment declined by simulated payment gateway"
            );
        }
        String txnId = "TXN-" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase();
        return new GatewayResult(true, txnId, null);
    }

    @Override
    public GatewayResult refund(
            String paymentReference,
            String providerTransactionId,
            BigDecimal amount,
            String currency
    ) {
        String refundTxnId = "RFD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase();
        return new GatewayResult(true, refundTxnId, null);
    }
}
