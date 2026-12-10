package com.example.Cart.client;

import com.example.Cart.config.ProductServiceProperties;
import com.example.Cart.dto.ProductSummaryResponse;
import com.example.Cart.exception.ResourceNotFoundException;
import com.example.Cart.exception.ServiceUnavailableException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * HTTP client for querying product details and stock from Product Service.
 */
@Component
public class RestProductServiceClient implements ProductServiceClient {

    private final RestClient restClient;

    public RestProductServiceClient(ProductServiceProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeoutMs());
        requestFactory.setReadTimeout(properties.getReadTimeoutMs());

        this.restClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public ProductSummaryResponse getProductById(Long productId) {
        try {
            ProductSummaryResponse response = restClient.get()
                    .uri("/api/products/{id}", productId)
                    .retrieve()
                    .body(ProductSummaryResponse.class);

            if (response == null || response.getId() == null || response.getPrice() == null) {
                throw new ServiceUnavailableException(
                        "Received invalid product payload from Product Service for id: " + productId,
                        null
                );
            }
            return response;
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Product not found with id: " + productId);
        } catch (RestClientException ex) {
            throw new ServiceUnavailableException(
                    "Product service is unavailable while fetching product id: " + productId,
                    ex
            );
        }
    }
}
