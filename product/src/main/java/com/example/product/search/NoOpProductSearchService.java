package com.example.product.search;

import com.example.product.dto.PagedResponse;
import com.example.product.dto.ProductResponse;
import com.example.product.dto.ProductSuggestionResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * Fallback search service active when app.opensearch.enabled=false (e.g. isolated unit/CRUD tests).
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.opensearch.enabled", havingValue = "false")
public class NoOpProductSearchService implements ProductSearchService {

    @Override
    public void indexProduct(ProductResponse product) {
        log.debug("OpenSearch disabled; skipping index for product {}", product.getId());
    }

    @Override
    public void deleteProduct(Long productId) {
        log.debug("OpenSearch disabled; skipping delete for product {}", productId);
    }

    @Override
    public long reindexAll(List<ProductResponse> products) {
        return 0;
    }

    @Override
    public PagedResponse<ProductResponse> search(
            String query,
            Long categoryId,
            String brand,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String sortBy,
            String sortDir,
            int page,
            int size
    ) {
        return PagedResponse.of(List.of(), Math.max(page, 0), Math.max(size, 1), 0);
    }

    @Override
    public List<ProductSuggestionResponse> autocomplete(String prefix, int limit) {
        return List.of();
    }
}
