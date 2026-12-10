package com.example.Cart.controller;

import com.example.Cart.dto.AddCartItemRequest;
import com.example.Cart.dto.CartResponse;
import com.example.Cart.dto.UpdateCartItemRequest;
import com.example.Cart.service.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cart")
@RequiredArgsConstructor
@Validated
@Tag(name = "Cart", description = "Shopping cart endpoints for authenticated users")
public class CartController {

    private final CartService cartService;

    @GetMapping
    @Operation(summary = "Get the current user's shopping cart")
    public ResponseEntity<CartResponse> getCart(Authentication authentication) {
        return ResponseEntity.ok(cartService.getCart(authentication.getName()));
    }

    @PostMapping("/items")
    @Operation(summary = "Add a product to the current user's cart")
    public ResponseEntity<CartResponse> addItem(
            @Valid @RequestBody AddCartItemRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(cartService.addItem(authentication.getName(), request));
    }

    @PutMapping("/items/{productId}")
    @Operation(summary = "Update the quantity of a product in the cart")
    public ResponseEntity<CartResponse> updateItemQuantity(
            @PathVariable @Positive(message = "productId must be positive") Long productId,
            @Valid @RequestBody UpdateCartItemRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(cartService.updateItemQuantity(authentication.getName(), productId, request));
    }

    @DeleteMapping("/items/{productId}")
    @Operation(summary = "Remove a product from the cart")
    public ResponseEntity<CartResponse> removeItem(
            @PathVariable @Positive(message = "productId must be positive") Long productId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(cartService.removeItem(authentication.getName(), productId));
    }

    @DeleteMapping
    @Operation(summary = "Clear all items from the current user's cart")
    public ResponseEntity<Void> clearCart(Authentication authentication) {
        cartService.clearCart(authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/validate")
    @Operation(summary = "Refresh product prices and verify stock for all cart items")
    public ResponseEntity<CartResponse> validateCart(Authentication authentication) {
        return ResponseEntity.ok(cartService.validateAndRefreshCart(authentication.getName()));
    }
}
