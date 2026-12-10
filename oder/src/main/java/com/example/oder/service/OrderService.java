package com.example.oder.service;

import com.example.oder.client.CartServiceClient;
import com.example.oder.client.ProductServiceClient;
import com.example.oder.dto.CartItemSummaryResponse;
import com.example.oder.dto.CartSummaryResponse;
import com.example.oder.dto.OrderItemRequest;
import com.example.oder.dto.OrderResponse;
import com.example.oder.dto.PagedResponse;
import com.example.oder.dto.PlaceOrderRequest;
import com.example.oder.dto.ProductSummaryResponse;
import com.example.oder.entity.Order;
import com.example.oder.entity.OrderItem;
import com.example.oder.entity.OrderStatus;
import com.example.oder.exception.BadRequestException;
import com.example.oder.exception.OrderStateException;
import com.example.oder.exception.ResourceNotFoundException;
import com.example.oder.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestrates order creation (with stock reservation & compensation), order queries, and cancellations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final ProductServiceClient productServiceClient;
    private final CartServiceClient cartServiceClient;

    @Transactional
    public OrderResponse placeOrder(String userEmail, String bearerToken, PlaceOrderRequest request) {
        boolean fromCart = request.getItems() == null || request.getItems().isEmpty();
        Map<Long, Integer> requestedQuantities = resolveRequestedQuantities(bearerToken, request, fromCart);

        Map<Long, Integer> reservedStock = new LinkedHashMap<>();
        Order order = Order.builder()
                .orderNumber(generateOrderNumber())
                .userEmail(userEmail)
                .status(OrderStatus.PENDING)
                .shippingAddress(request.getShippingAddress().trim())
                .notes(request.getNotes() != null && !request.getNotes().isBlank() ? request.getNotes().trim() : null)
                .totalAmount(BigDecimal.ZERO)
                .build();

        try {
            BigDecimal totalAmount = BigDecimal.ZERO;

            for (Map.Entry<Long, Integer> entry : requestedQuantities.entrySet()) {
                Long productId = entry.getKey();
                int quantity = entry.getValue();

                ProductSummaryResponse product = productServiceClient.reserveStock(productId, quantity, bearerToken);
                reservedStock.put(productId, quantity);

                BigDecimal subtotal = product.getPrice().multiply(BigDecimal.valueOf(quantity));
                totalAmount = totalAmount.add(subtotal);

                OrderItem item = OrderItem.builder()
                        .productId(product.getId())
                        .productName(product.getName())
                        .unitPrice(product.getPrice())
                        .imageUrl(product.getImageUrl())
                        .quantity(quantity)
                        .subtotal(subtotal)
                        .build();
                order.addItem(item);
            }

            order.setTotalAmount(totalAmount);
            Order savedOrder = orderRepository.save(order);

            if (fromCart) {
                clearCartBestEffort(userEmail, bearerToken);
            }

            return OrderResponse.from(savedOrder);
        } catch (RuntimeException ex) {
            compensateReservedStock(reservedStock, bearerToken);
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public PagedResponse<OrderResponse> getMyOrders(String userEmail, int page, int size) {
        Page<Order> orderPage = orderRepository.findByUserEmailOrderByCreatedAtDesc(
                userEmail,
                PageRequest.of(page, size)
        );
        return PagedResponse.from(orderPage, OrderResponse::from);
    }

    @Transactional(readOnly = true)
    public PagedResponse<OrderResponse> getAllOrders(int page, int size) {
        Page<Order> orderPage = orderRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(page, size));
        return PagedResponse.from(orderPage, OrderResponse::from);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrderById(Long orderId, String userEmail, boolean isAdmin) {
        Order order = findOrderOrThrow(orderId);
        verifyAccess(order, userEmail, isAdmin);
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrderByNumber(String orderNumber, String userEmail, boolean isAdmin) {
        Order order = orderRepository.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with orderNumber: " + orderNumber));
        verifyAccess(order, userEmail, isAdmin);
        return OrderResponse.from(order);
    }

    @Transactional
    public OrderResponse cancelOrder(Long orderId, String userEmail, boolean isAdmin, String bearerToken) {
        Order order = findOrderOrThrow(orderId);
        verifyAccess(order, userEmail, isAdmin);

        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new OrderStateException("Order is already cancelled");
        }
        if (order.getStatus() == OrderStatus.SHIPPED || order.getStatus() == OrderStatus.DELIVERED) {
            throw new OrderStateException("Cannot cancel an order with status: " + order.getStatus());
        }

        releaseOrderItemsStock(order, bearerToken);
        order.setStatus(OrderStatus.CANCELLED);
        Order savedOrder = orderRepository.save(order);
        return OrderResponse.from(savedOrder);
    }

    @Transactional
    public OrderResponse updateOrderStatus(Long orderId, OrderStatus targetStatus, String bearerToken) {
        Order order = findOrderOrThrow(orderId);
        OrderStatus currentStatus = order.getStatus();

        if (currentStatus == targetStatus) {
            return OrderResponse.from(order);
        }
        if (currentStatus == OrderStatus.CANCELLED) {
            throw new OrderStateException("Cannot change status of a cancelled order");
        }
        if (currentStatus == OrderStatus.DELIVERED) {
            throw new OrderStateException("Cannot change status of a delivered order");
        }
        if (targetStatus == OrderStatus.PENDING) {
            throw new OrderStateException("Cannot transition order back to PENDING");
        }
        if (currentStatus == OrderStatus.SHIPPED && targetStatus != OrderStatus.DELIVERED) {
            throw new OrderStateException("Shipped orders can only transition to DELIVERED");
        }

        if (targetStatus == OrderStatus.CANCELLED) {
            releaseOrderItemsStock(order, bearerToken);
        }

        order.setStatus(targetStatus);
        Order savedOrder = orderRepository.save(order);
        return OrderResponse.from(savedOrder);
    }

    private Map<Long, Integer> resolveRequestedQuantities(
            String bearerToken,
            PlaceOrderRequest request,
            boolean fromCart
    ) {
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        if (!fromCart) {
            for (OrderItemRequest item : request.getItems()) {
                quantities.merge(item.getProductId(), item.getQuantity(), Integer::sum);
            }
            return quantities;
        }

        CartSummaryResponse cart = cartServiceClient.getCart(bearerToken);
        if (cart == null || cart.getItems() == null || cart.getItems().isEmpty()) {
            throw new BadRequestException("Cannot place order because your shopping cart is empty");
        }

        for (CartItemSummaryResponse item : cart.getItems()) {
            if (item.getProductId() == null || item.getQuantity() == null || item.getQuantity() < 1) {
                throw new BadRequestException("Invalid cart item payload received from Cart Service");
            }
            quantities.merge(item.getProductId(), item.getQuantity(), Integer::sum);
        }
        return quantities;
    }

    private void releaseOrderItemsStock(Order order, String bearerToken) {
        for (OrderItem item : order.getItems()) {
            productServiceClient.releaseStock(item.getProductId(), item.getQuantity(), bearerToken);
        }
    }

    private void compensateReservedStock(Map<Long, Integer> reservedStock, String bearerToken) {
        for (Map.Entry<Long, Integer> entry : reservedStock.entrySet()) {
            try {
                productServiceClient.releaseStock(entry.getKey(), entry.getValue(), bearerToken);
            } catch (Exception ex) {
                log.error(
                        "Failed to release compensated stock for productId={} qty={}: {}",
                        entry.getKey(),
                        entry.getValue(),
                        ex.getMessage()
                );
            }
        }
    }

    private void clearCartBestEffort(String userEmail, String bearerToken) {
        try {
            cartServiceClient.clearCart(bearerToken);
        } catch (Exception ex) {
            log.warn("Order placed for user={}, but failed to clear cart: {}", userEmail, ex.getMessage());
        }
    }

    private Order findOrderOrThrow(Long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));
    }

    private void verifyAccess(Order order, String userEmail, boolean isAdmin) {
        if (!isAdmin && !order.getUserEmail().equalsIgnoreCase(userEmail)) {
            throw new AccessDeniedException("You are not authorized to access this order");
        }
    }

    private String generateOrderNumber() {
        return "ORD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }
}
