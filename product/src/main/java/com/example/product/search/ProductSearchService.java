package com.example.product.search;

import com.example.product.dto.PagedResponse;
import com.example.product.dto.ProductResponse;
import com.example.product.dto.ProductSuggestionResponse;

import java.math.BigDecimal;
import java.util.List;

public interface ProductSearchService {

    void indexProduct(ProductResponse product);

    void deleteProduct(Long productId);

    long reindexAll(List<ProductResponse> products);

    PagedResponse<ProductResponse> search(
            String query,
            Long categoryId,
            String brand,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String sortBy,
            String sortDir,
            int page,
            int size
    );

    List<ProductSuggestionResponse> autocomplete(String prefix, int limit);
}
