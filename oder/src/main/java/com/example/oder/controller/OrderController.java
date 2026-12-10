package com.example.oder.controller;

import com.example.oder.dto.OrderResponse;
import com.example.oder.dto.PagedResponse;
import com.example.oder.dto.PlaceOrderRequest;
import com.example.oder.dto.UpdateOrderStatusRequest;
import com.example.oder.service.OrderService;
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
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
@Validated
@Tag(name = "Orders", description = "Order placement, checkout, history, and status management endpoints")
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    @Operation(summary = "Place a new order (from request items or from the user's Cart Service cart)")
    public ResponseEntity<OrderResponse> placeOrder(
            @Valid @RequestBody PlaceOrderRequest request,
            Authentication authentication
    ) {
        OrderResponse response = orderService.placeOrder(
                authentication.getName(),
                extractToken(authentication),
                request
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    @Operation(summary = "Get the current user's order history")
    public ResponseEntity<PagedResponse<OrderResponse>> getMyOrders(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
            Authentication authentication
    ) {
        return ResponseEntity.ok(orderService.getMyOrders(authentication.getName(), page, size));
    }

    @GetMapping("/admin/all")
    @Operation(summary = "List all customer orders (ADMIN)")
    public ResponseEntity<PagedResponse<OrderResponse>> getAllOrders(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(orderService.getAllOrders(page, size));
    }

    @GetMapping("/number/{orderNumber}")
    @Operation(summary = "Get an order by order number")
    public ResponseEntity<OrderResponse> getOrderByNumber(
            @PathVariable @NotBlank String orderNumber,
            Authentication authentication
    ) {
        return ResponseEntity.ok(orderService.getOrderByNumber(
                orderNumber,
                authentication.getName(),
                isAdmin(authentication)
        ));
    }

    @GetMapping("/{orderId}")
    @Operation(summary = "Get an order by ID")
    public ResponseEntity<OrderResponse> getOrderById(
            @PathVariable @Positive(message = "orderId must be positive") Long orderId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(orderService.getOrderById(
                orderId,
                authentication.getName(),
                isAdmin(authentication)
        ));
    }

    @PostMapping("/{orderId}/cancel")
    @Operation(summary = "Cancel an order and release reserved product stock")
    public ResponseEntity<OrderResponse> cancelOrder(
            @PathVariable @Positive(message = "orderId must be positive") Long orderId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(orderService.cancelOrder(
                orderId,
                authentication.getName(),
                isAdmin(authentication),
                extractToken(authentication)
        ));
    }

    @PatchMapping("/{orderId}/status")
    @Operation(summary = "Update an order's fulfillment status (ADMIN)")
    public ResponseEntity<OrderResponse> updateOrderStatus(
            @PathVariable @Positive(message = "orderId must be positive") Long orderId,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(orderService.updateOrderStatus(
                orderId,
                request.getStatus(),
                extractToken(authentication)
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
