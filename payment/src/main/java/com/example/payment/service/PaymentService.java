package com.example.payment.service;

import com.example.payment.client.OrderServiceClient;
import com.example.payment.config.PaymentProperties;
import com.example.payment.dto.CreatePaymentRequest;
import com.example.payment.dto.OrderSummaryResponse;
import com.example.payment.dto.PagedResponse;
import com.example.payment.dto.PaymentResponse;
import com.example.payment.dto.RefundRequest;
import com.example.payment.entity.Payment;
import com.example.payment.entity.PaymentMethod;
import com.example.payment.entity.PaymentStatus;
import com.example.payment.exception.BadRequestException;
import com.example.payment.exception.PaymentStateException;
import com.example.payment.exception.ResourceNotFoundException;
import com.example.payment.gateway.PaymentGateway;
import com.example.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Orchestrates payment processing, idempotency, Order Service status sync, queries, and refunds.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final List<PaymentStatus> ACTIVE_OR_COMPLETED_STATUSES = List.of(
            PaymentStatus.PENDING,
            PaymentStatus.SUCCEEDED,
            PaymentStatus.PARTIALLY_REFUNDED,
            PaymentStatus.REFUNDED
    );

    private final PaymentRepository paymentRepository;
    private final OrderServiceClient orderServiceClient;
    private final PaymentGateway paymentGateway;
    private final PaymentProperties paymentProperties;

    @Transactional
    public PaymentResponse createPayment(
            String userEmail,
            boolean isAdmin,
            String bearerToken,
            String headerIdempotencyKey,
            CreatePaymentRequest request
    ) {
        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.getIdempotencyKey());
        if (idempotencyKey != null) {
            Optional<Payment> existing = paymentRepository.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                Payment existingPayment = existing.get();
                verifyAccess(existingPayment, userEmail, isAdmin);
                if (!existingPayment.getOrderId().equals(request.getOrderId())) {
                    throw new PaymentStateException("Idempotency key is already bound to a different order");
                }
                return PaymentResponse.from(existingPayment);
            }
        }

        if (paymentRepository.existsByOrderIdAndStatusIn(request.getOrderId(), ACTIVE_OR_COMPLETED_STATUSES)) {
            throw new PaymentStateException("An active or completed payment already exists for orderId: " + request.getOrderId());
        }

        String cardLast4 = extractAndValidateMethodDetails(request);
        String currency = resolveCurrency(request.getCurrency());

        OrderSummaryResponse order = orderServiceClient.getOrderById(request.getOrderId(), bearerToken);
        if (!isAdmin && order.getUserEmail() != null && !order.getUserEmail().equalsIgnoreCase(userEmail)) {
            throw new AccessDeniedException("You are not authorized to pay for this order");
        }
        if (!"PENDING".equalsIgnoreCase(order.getStatus())) {
            throw new PaymentStateException("Order cannot be paid in status: " + order.getStatus());
        }
        if (order.getTotalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("Order total amount must be greater than zero");
        }

        String paymentReference = generatePaymentReference();
        String ownerEmail = StringUtils.hasText(order.getUserEmail()) ? order.getUserEmail() : userEmail;

        Payment payment = Payment.builder()
                .paymentReference(paymentReference)
                .idempotencyKey(idempotencyKey)
                .orderId(order.getId())
                .orderNumber(order.getOrderNumber())
                .userEmail(ownerEmail)
                .amount(order.getTotalAmount())
                .refundedAmount(BigDecimal.ZERO)
                .currency(currency)
                .paymentMethod(request.getPaymentMethod())
                .status(PaymentStatus.PENDING)
                .cardLast4(cardLast4)
                .build();

        boolean simulateFailure = Boolean.TRUE.equals(request.getSimulateFailure());
        if (request.getPaymentMethod() == PaymentMethod.COD) {
            if (simulateFailure) {
                payment.setStatus(PaymentStatus.FAILED);
                payment.setFailureReason("Cash on delivery rejected for order");
                return PaymentResponse.from(paymentRepository.save(payment));
            }
            payment.setStatus(PaymentStatus.PENDING);
            payment.setProviderTransactionId("COD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
            payment.setOrderSynced(syncOrderStatusBestEffort(order.getId(), "CONFIRMED"));
            return PaymentResponse.from(paymentRepository.save(payment));
        }

        PaymentGateway.GatewayResult result = paymentGateway.charge(
                paymentReference,
                order.getTotalAmount(),
                currency,
                request.getPaymentMethod(),
                cardLast4,
                simulateFailure
        );

        if (result.succeeded()) {
            payment.setStatus(PaymentStatus.SUCCEEDED);
            payment.setProviderTransactionId(result.providerTransactionId());
            payment.setPaidAt(Instant.now());
            payment.setOrderSynced(syncOrderStatusBestEffort(order.getId(), "CONFIRMED"));
        } else {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setFailureReason(result.failureReason());
        }

        return PaymentResponse.from(paymentRepository.save(payment));
    }

    @Transactional
    public PaymentResponse capturePendingPayment(Long paymentId) {
        Payment payment = findPaymentOrThrow(paymentId);
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new PaymentStateException("Only PENDING payments can be captured; current status: " + payment.getStatus());
        }

        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setPaidAt(Instant.now());
        if (!payment.isOrderSynced()) {
            payment.setOrderSynced(syncOrderStatusBestEffort(payment.getOrderId(), "CONFIRMED"));
        }
        return PaymentResponse.from(paymentRepository.save(payment));
    }

    @Transactional(readOnly = true)
    public PagedResponse<PaymentResponse> getMyPayments(String userEmail, int page, int size) {
        Page<Payment> payments = paymentRepository.findByUserEmailOrderByCreatedAtDesc(
                userEmail,
                PageRequest.of(page, size)
        );
        return PagedResponse.from(payments, PaymentResponse::from);
    }

    @Transactional(readOnly = true)
    public PagedResponse<PaymentResponse> getAllPayments(PaymentStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size);
        Page<Payment> payments = status != null
                ? paymentRepository.findByStatusOrderByCreatedAtDesc(status, pageable)
                : paymentRepository.findAllByOrderByCreatedAtDesc(pageable);
        return PagedResponse.from(payments, PaymentResponse::from);
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPaymentById(Long paymentId, String userEmail, boolean isAdmin) {
        Payment payment = findPaymentOrThrow(paymentId);
        verifyAccess(payment, userEmail, isAdmin);
        return PaymentResponse.from(payment);
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPaymentByReference(String paymentReference, String userEmail, boolean isAdmin) {
        Payment payment = paymentRepository.findByPaymentReference(paymentReference)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found with reference: " + paymentReference));
        verifyAccess(payment, userEmail, isAdmin);
        return PaymentResponse.from(payment);
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> getPaymentsByOrderId(Long orderId, String userEmail, boolean isAdmin, String bearerToken) {
        OrderSummaryResponse order = orderServiceClient.getOrderById(orderId, bearerToken);
        if (!isAdmin && order.getUserEmail() != null && !order.getUserEmail().equalsIgnoreCase(userEmail)) {
            throw new AccessDeniedException("You are not authorized to view payments for this order");
        }
        return paymentRepository.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .map(PaymentResponse::from)
                .toList();
    }

    @Transactional
    public PaymentResponse refundPayment(
            Long paymentId,
            String userEmail,
            boolean isAdmin,
            String bearerToken,
            RefundRequest request
    ) {
        Payment payment = findPaymentOrThrow(paymentId);
        verifyAccess(payment, userEmail, isAdmin);

        if (payment.getStatus() != PaymentStatus.SUCCEEDED && payment.getStatus() != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new PaymentStateException("Cannot refund payment with status: " + payment.getStatus());
        }

        BigDecimal remainingRefundable = payment.getAmount().subtract(payment.getRefundedAmount());
        if (remainingRefundable.compareTo(BigDecimal.ZERO) <= 0) {
            throw new PaymentStateException("Payment is already fully refunded");
        }

        BigDecimal requestedAmount = request != null && request.getAmount() != null
                ? request.getAmount()
                : remainingRefundable;

        if (requestedAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("Refund amount must be greater than zero");
        }
        if (requestedAmount.compareTo(remainingRefundable) > 0) {
            throw new BadRequestException("Refund amount exceeds remaining refundable balance of " + remainingRefundable);
        }

        PaymentGateway.GatewayResult refundResult = paymentGateway.refund(
                payment.getPaymentReference(),
                payment.getProviderTransactionId(),
                requestedAmount,
                payment.getCurrency()
        );
        if (!refundResult.succeeded()) {
            throw new PaymentStateException("Refund rejected by gateway: " + refundResult.failureReason());
        }

        BigDecimal updatedRefundedAmount = payment.getRefundedAmount().add(requestedAmount);
        payment.setRefundedAmount(updatedRefundedAmount);
        payment.setRefundedAt(Instant.now());

        boolean fullyRefunded = updatedRefundedAmount.compareTo(payment.getAmount()) >= 0;
        payment.setStatus(fullyRefunded ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);

        if (request != null && Boolean.TRUE.equals(request.getCancelOrder()) && fullyRefunded) {
            cancelOrderBestEffort(payment.getOrderId(), bearerToken);
        }

        return PaymentResponse.from(paymentRepository.save(payment));
    }

    private String resolveIdempotencyKey(String headerKey, String bodyKey) {
        if (StringUtils.hasText(headerKey)) {
            return headerKey.trim();
        }
        if (StringUtils.hasText(bodyKey)) {
            return bodyKey.trim();
        }
        return null;
    }

    private String extractAndValidateMethodDetails(CreatePaymentRequest request) {
        if (request.getPaymentMethod() == PaymentMethod.CARD && StringUtils.hasText(request.getCardNumber())) {
            String digitsOnly = request.getCardNumber().replaceAll("\\s+|-", "");
            if (!digitsOnly.matches("^\\d{13,19}$")) {
                throw new BadRequestException("cardNumber must contain 13 to 19 digits");
            }
            return digitsOnly.substring(digitsOnly.length() - 4);
        }
        if (request.getPaymentMethod() == PaymentMethod.UPI
                && StringUtils.hasText(request.getUpiId())
                && !request.getUpiId().contains("@")) {
            throw new BadRequestException("upiId must be a valid UPI handle containing '@'");
        }
        return null;
    }

    private String resolveCurrency(String requestedCurrency) {
        String raw = StringUtils.hasText(requestedCurrency)
                ? requestedCurrency
                : paymentProperties.getDefaultCurrency();
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    private boolean syncOrderStatusBestEffort(Long orderId, String targetStatus) {
        try {
            return orderServiceClient.updateOrderStatus(orderId, targetStatus);
        } catch (Exception ex) {
            log.warn("Payment recorded for orderId={}, but failed to update order status to {}: {}",
                    orderId, targetStatus, ex.getMessage());
            return false;
        }
    }

    private void cancelOrderBestEffort(Long orderId, String bearerToken) {
        try {
            orderServiceClient.cancelOrder(orderId, bearerToken);
        } catch (Exception ex) {
            log.warn("Payment refunded for orderId={}, but failed to cancel order: {}", orderId, ex.getMessage());
        }
    }

    private Payment findPaymentOrThrow(Long paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found with id: " + paymentId));
    }

    private void verifyAccess(Payment payment, String userEmail, boolean isAdmin) {
        if (!isAdmin && !payment.getUserEmail().equalsIgnoreCase(userEmail)) {
            throw new AccessDeniedException("You are not authorized to access this payment");
        }
    }

    private String generatePaymentReference() {
        return "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }
}
