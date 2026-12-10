package com.example.payment.controller;

import com.example.payment.dto.CreatePaymentRequest;
import com.example.payment.dto.PagedResponse;
import com.example.payment.dto.PaymentResponse;
import com.example.payment.dto.RefundRequest;
import com.example.payment.entity.PaymentStatus;
import com.example.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
@Validated
@Tag(name = "Payments", description = "Order payment processing, idempotent retries, history, and refund endpoints")
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping
    @Operation(summary = "Process a payment for a PENDING order")
    public ResponseEntity<PaymentResponse> createPayment(
            @Valid @RequestBody CreatePaymentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication
    ) {
        PaymentResponse response = paymentService.createPayment(
                authentication.getName(),
                isAdmin(authentication),
                extractToken(authentication),
                idempotencyKey,
                request
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    @Operation(summary = "Get the current user's payment history")
    public ResponseEntity<PagedResponse<PaymentResponse>> getMyPayments(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
            Authentication authentication
    ) {
        return ResponseEntity.ok(paymentService.getMyPayments(authentication.getName(), page, size));
    }

    @GetMapping("/admin/all")
    @Operation(summary = "List all payments with optional status filter (ADMIN)")
    public ResponseEntity<PagedResponse<PaymentResponse>> getAllPayments(
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(paymentService.getAllPayments(status, page, size));
    }

    @GetMapping("/reference/{paymentReference}")
    @Operation(summary = "Get a payment by payment reference")
    public ResponseEntity<PaymentResponse> getPaymentByReference(
            @PathVariable @NotBlank String paymentReference,
            Authentication authentication
    ) {
        return ResponseEntity.ok(paymentService.getPaymentByReference(
                paymentReference,
                authentication.getName(),
                isAdmin(authentication)
        ));
    }

    @GetMapping("/order/{orderId}")
    @Operation(summary = "Get all payment attempts for an order")
    public ResponseEntity<List<PaymentResponse>> getPaymentsByOrderId(
            @PathVariable @Positive(message = "orderId must be positive") Long orderId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(paymentService.getPaymentsByOrderId(
                orderId,
                authentication.getName(),
                isAdmin(authentication),
                extractToken(authentication)
        ));
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Get a payment by ID")
    public ResponseEntity<PaymentResponse> getPaymentById(
            @PathVariable @Positive(message = "paymentId must be positive") Long paymentId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(paymentService.getPaymentById(
                paymentId,
                authentication.getName(),
                isAdmin(authentication)
        ));
    }

    @PostMapping("/{paymentId}/capture")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Capture a PENDING payment (e.g. Cash on Delivery) (ADMIN)")
    public ResponseEntity<PaymentResponse> capturePendingPayment(
            @PathVariable @Positive(message = "paymentId must be positive") Long paymentId
    ) {
        return ResponseEntity.ok(paymentService.capturePendingPayment(paymentId));
    }

    @PostMapping("/{paymentId}/refund")
    @Operation(summary = "Refund a succeeded payment (full or partial)")
    public ResponseEntity<PaymentResponse> refundPayment(
            @PathVariable @Positive(message = "paymentId must be positive") Long paymentId,
            @Valid @RequestBody(required = false) RefundRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(paymentService.refundPayment(
                paymentId,
                authentication.getName(),
                isAdmin(authentication),
                extractToken(authentication),
                request
        ));
    }

    private String extractToken(Authentication authentication) {
        Object credentials = authentication.getCredentials();
        return credentials instanceof String token ? token : null;
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }
}
