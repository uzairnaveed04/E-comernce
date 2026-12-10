package com.example.oder.client;

import com.example.oder.config.ProductServiceProperties;
import com.example.oder.dto.ProductSummaryResponse;
import com.example.oder.dto.StockAdjustmentRequest;
import com.example.oder.exception.BadRequestException;
import com.example.oder.exception.InsufficientStockException;
import com.example.oder.exception.ResourceNotFoundException;
import com.example.oder.exception.ServiceUnavailableException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * HTTP client for querying product details and reserving/releasing stock in Product Service.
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
            return requireValidPayload(response, productId);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Product not found with id: " + productId);
        } catch (RestClientException ex) {
            throw new ServiceUnavailableException(
                    "Product service is unavailable while fetching product id: " + productId,
                    ex
            );
        }
    }

    @Override
    public ProductSummaryResponse reserveStock(Long productId, int quantity, String bearerToken) {
        return adjustStock("/api/products/{id}/stock/reserve", "reserve", productId, quantity, bearerToken);
    }

    @Override
    public ProductSummaryResponse releaseStock(Long productId, int quantity, String bearerToken) {
        return adjustStock("/api/products/{id}/stock/release", "release", productId, quantity, bearerToken);
    }

    private ProductSummaryResponse adjustStock(
            String uriTemplate,
            String action,
            Long productId,
            int quantity,
            String bearerToken
    ) {
        try {
            RestClient.RequestBodySpec spec = restClient.post()
                    .uri(uriTemplate, productId)
                    .contentType(MediaType.APPLICATION_JSON);

            if (bearerToken != null && !bearerToken.isBlank()) {
                spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
            }

            ProductSummaryResponse response = spec
                    .body(new StockAdjustmentRequest(quantity))
                    .retrieve()
                    .body(ProductSummaryResponse.class);

            return requireValidPayload(response, productId);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Product not found with id: " + productId);
        } catch (HttpClientErrorException.Conflict ex) {
            throw new InsufficientStockException("Insufficient stock for product id: " + productId);
        } catch (HttpClientErrorException.BadRequest ex) {
            throw new BadRequestException("Invalid stock " + action + " request for product id: " + productId);
        } catch (RestClientException ex) {
            throw new ServiceUnavailableException(
                    "Product service is unavailable while attempting to " + action + " stock for product id: " + productId,
                    ex
            );
        }
    }

    private ProductSummaryResponse requireValidPayload(ProductSummaryResponse response, Long productId) {
        if (response == null || response.getId() == null || response.getPrice() == null) {
            throw new ServiceUnavailableException(
                    "Received invalid product payload from Product Service for id: " + productId,
                    null
            );
        }
        return response;
    }
}
