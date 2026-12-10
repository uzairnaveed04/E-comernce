package com.example.oder.client;

import com.example.oder.config.CartServiceProperties;
import com.example.oder.dto.CartSummaryResponse;
import com.example.oder.exception.ServiceUnavailableException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * HTTP client for reading and clearing the user's cart in Cart Service.
 */
@Component
public class RestCartServiceClient implements CartServiceClient {

    private final RestClient restClient;

    public RestCartServiceClient(CartServiceProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeoutMs());
        requestFactory.setReadTimeout(properties.getReadTimeoutMs());

        this.restClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public CartSummaryResponse getCart(String bearerToken) {
        try {
            return restClient.get()
                    .uri("/api/cart")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                    .retrieve()
                    .body(CartSummaryResponse.class);
        } catch (RestClientException ex) {
            throw new ServiceUnavailableException("Cart service is unavailable while fetching cart", ex);
        }
    }

    @Override
    public void clearCart(String bearerToken) {
        try {
            restClient.delete()
                    .uri("/api/cart")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            throw new ServiceUnavailableException("Cart service is unavailable while clearing cart", ex);
        }
    }
}
