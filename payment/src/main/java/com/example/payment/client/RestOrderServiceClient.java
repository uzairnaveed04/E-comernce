package com.example.payment.client;

import com.example.payment.config.OrderServiceProperties;
import com.example.payment.dto.OrderSummaryResponse;
import com.example.payment.dto.UpdateOrderStatusRequest;
import com.example.payment.exception.BadRequestException;
import com.example.payment.exception.PaymentStateException;
import com.example.payment.exception.ResourceNotFoundException;
import com.example.payment.exception.ServiceUnavailableException;
import com.example.payment.security.JwtTokenProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * HTTP client for querying orders and syncing order confirmation/cancellation with Order Service.
 */
@Component
public class RestOrderServiceClient implements OrderServiceClient {

    private final OrderServiceProperties properties;
    private final JwtTokenProvider jwtTokenProvider;
    private final RestClient customRestClient;
    private volatile RestClient defaultRestClient;

    @Autowired
    public RestOrderServiceClient(
            OrderServiceProperties properties,
            JwtTokenProvider jwtTokenProvider
    ) {
        this.properties = properties;
        this.jwtTokenProvider = jwtTokenProvider;
        this.customRestClient = null;
    }

    public RestOrderServiceClient(
            RestClient.Builder restClientBuilder,
            OrderServiceProperties properties,
            JwtTokenProvider jwtTokenProvider
    ) {
        this.properties = properties;
        this.jwtTokenProvider = jwtTokenProvider;
        this.customRestClient = restClientBuilder
                .baseUrl(properties.getBaseUrl())
                .build();
    }

    private RestClient getRestClient() {
        if (customRestClient != null) {
            return customRestClient;
        }
        RestClient client = defaultRestClient;
        if (client == null) {
            synchronized (this) {
                client = defaultRestClient;
                if (client == null) {
                    // Use Java's HttpClient because HttpURLConnection (SimpleClientHttpRequestFactory) rejects HTTP PATCH.
                    HttpClient httpClient = HttpClient.newBuilder()
                            .version(HttpClient.Version.HTTP_1_1)
                            .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                            .build();
                    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
                    requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));

                    client = RestClient.builder()
                            .baseUrl(properties.getBaseUrl())
                            .requestFactory(requestFactory)
                            .build();
                    defaultRestClient = client;
                }
            }
        }
        return client;
    }

    @Override
    public OrderSummaryResponse getOrderById(Long orderId, String bearerToken) {
        try {
            RestClient.RequestHeadersSpec<?> spec = getRestClient().get()
                    .uri("/api/orders/{id}", orderId);

            if (bearerToken != null && !bearerToken.isBlank()) {
                spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
            }

            OrderSummaryResponse response = spec.retrieve().body(OrderSummaryResponse.class);
            return requireValidPayload(response, orderId);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Order not found with id: " + orderId);
        } catch (HttpClientErrorException.Forbidden ex) {
            throw new AccessDeniedException("You are not authorized to pay for this order");
        } catch (HttpClientErrorException.BadRequest ex) {
            throw new BadRequestException("Invalid order lookup request for orderId: " + orderId);
        } catch (RestClientException ex) {
            throw new ServiceUnavailableException(
                    "Order service is unavailable while fetching order id: " + orderId,
                    ex
            );
        }
    }

    @Override
    public boolean updateOrderStatus(Long orderId, String status) {
        try {
            String serviceToken = jwtTokenProvider.generateServiceToken();
            getRestClient().patch()
                    .uri("/api/orders/{id}/status", orderId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new UpdateOrderStatusRequest(status))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden ex) {
            throw new AccessDeniedException("Not authorized to update status for order id: " + orderId);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Order not found with id: " + orderId);
        } catch (HttpClientErrorException.Conflict ex) {
            throw new PaymentStateException("Order state conflict while updating order id: " + orderId);
        } catch (RestClientException ex) {
            throw new ServiceUnavailableException(
                    "Order service is unavailable while updating status for order id: " + orderId,
                    ex
            );
        }
    }

    @Override
    public boolean cancelOrder(Long orderId, String bearerToken) {
        try {
            String token = (bearerToken != null && !bearerToken.isBlank())
                    ? bearerToken
                    : jwtTokenProvider.generateServiceToken();
            getRestClient().post()
                    .uri("/api/orders/{id}/cancel", orderId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Order not found with id: " + orderId);
        } catch (HttpClientErrorException.Conflict ex) {
            throw new PaymentStateException("Order cannot be cancelled in its current state for order id: " + orderId);
        } catch (RestClientException ex) {
            throw new ServiceUnavailableException(
                    "Order service is unavailable while cancelling order id: " + orderId,
                    ex
            );
        }
    }

    private OrderSummaryResponse requireValidPayload(OrderSummaryResponse response, Long orderId) {
        if (response == null || response.getId() == null || response.getTotalAmount() == null) {
            throw new ServiceUnavailableException(
                    "Received invalid order payload from Order Service for id: " + orderId,
                    null
            );
        }
        return response;
    }
}
