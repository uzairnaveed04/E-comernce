package com.example.Cart.service;

import com.example.Cart.client.ProductServiceClient;
import com.example.Cart.dto.AddCartItemRequest;
import com.example.Cart.dto.CartResponse;
import com.example.Cart.dto.ProductSummaryResponse;
import com.example.Cart.dto.UpdateCartItemRequest;
import com.example.Cart.entity.Cart;
import com.example.Cart.entity.CartItem;
import com.example.Cart.exception.InsufficientStockException;
import com.example.Cart.exception.ResourceNotFoundException;
import com.example.Cart.repository.CartRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages per-user shopping carts and validates product availability via Product Service.
 */
@Service
@RequiredArgsConstructor
public class CartService {

    private final CartRepository cartRepository;
    private final ProductServiceClient productServiceClient;

    @Transactional(readOnly = true)
    public CartResponse getCart(String userEmail) {
        return cartRepository.findByUserEmail(userEmail)
                .map(CartResponse::from)
                .orElseGet(() -> CartResponse.empty(userEmail));
    }

    @Transactional
    public CartResponse addItem(String userEmail, AddCartItemRequest request) {
        Cart cart = cartRepository.findByUserEmail(userEmail)
                .orElseGet(() -> Cart.builder().userEmail(userEmail).build());

        CartItem existingItem = cart.findItemByProductId(request.getProductId()).orElse(null);
        int targetQuantity = (existingItem != null ? existingItem.getQuantity() : 0) + request.getQuantity();

        ProductSummaryResponse product = fetchAndVerifyStock(request.getProductId(), targetQuantity);

        if (existingItem != null) {
            existingItem.setQuantity(targetQuantity);
            applyProductSnapshot(existingItem, product);
        } else {
            CartItem newItem = CartItem.builder()
                    .productId(product.getId())
                    .productName(product.getName())
                    .unitPrice(product.getPrice())
                    .imageUrl(product.getImageUrl())
                    .quantity(targetQuantity)
                    .build();
            cart.addItem(newItem);
        }

        return CartResponse.from(cartRepository.save(cart));
    }

    @Transactional
    public CartResponse updateItemQuantity(String userEmail, Long productId, UpdateCartItemRequest request) {
        Cart cart = cartRepository.findByUserEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Cart not found for user: " + userEmail));

        CartItem item = cart.findItemByProductId(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product " + productId + " is not in your cart"));

        ProductSummaryResponse product = fetchAndVerifyStock(productId, request.getQuantity());
        item.setQuantity(request.getQuantity());
        applyProductSnapshot(item, product);

        return CartResponse.from(cartRepository.save(cart));
    }

    @Transactional
    public CartResponse removeItem(String userEmail, Long productId) {
        Cart cart = cartRepository.findByUserEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Cart not found for user: " + userEmail));

        CartItem item = cart.findItemByProductId(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product " + productId + " is not in your cart"));

        cart.removeItem(item);
        return CartResponse.from(cartRepository.save(cart));
    }

    @Transactional
    public void clearCart(String userEmail) {
        cartRepository.findByUserEmail(userEmail).ifPresent(cart -> {
            cart.clearItems();
            cartRepository.save(cart);
        });
    }

    @Transactional
    public CartResponse validateAndRefreshCart(String userEmail) {
        Cart cart = cartRepository.findByUserEmail(userEmail).orElse(null);
        if (cart == null || cart.getItems().isEmpty()) {
            return CartResponse.empty(userEmail);
        }

        for (CartItem item : cart.getItems()) {
            ProductSummaryResponse product = fetchAndVerifyStock(item.getProductId(), item.getQuantity());
            applyProductSnapshot(item, product);
        }

        return CartResponse.from(cartRepository.save(cart));
    }

    private ProductSummaryResponse fetchAndVerifyStock(Long productId, int requestedQuantity) {
        ProductSummaryResponse product = productServiceClient.getProductById(productId);
        int available = product.getStockQuantity() != null ? product.getStockQuantity() : 0;
        if (available < requestedQuantity) {
            throw new InsufficientStockException(
                    "Insufficient stock for product '" + product.getName()
                            + "': requested " + requestedQuantity + ", available " + available
            );
        }
        return product;
    }

    private void applyProductSnapshot(CartItem item, ProductSummaryResponse product) {
        item.setProductName(product.getName());
        item.setUnitPrice(product.getPrice());
        item.setImageUrl(product.getImageUrl());
    }
}
