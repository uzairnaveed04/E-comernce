package com.example.product.search;

import com.example.product.config.OpenSearchProperties;
import com.example.product.dto.PagedResponse;
import com.example.product.dto.ProductResponse;
import com.example.product.dto.ProductSuggestionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.opensearch.client.json.JsonData;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.opensearch._types.SortOptions;
import org.opensearch.client.opensearch._types.SortOrder;
import org.opensearch.client.opensearch._types.query_dsl.BoolQuery;
import org.opensearch.client.opensearch._types.query_dsl.Query;
import org.opensearch.client.opensearch._types.query_dsl.RangeQuery;
import org.opensearch.client.opensearch._types.query_dsl.TextQueryType;
import org.opensearch.client.opensearch.core.BulkRequest;
import org.opensearch.client.opensearch.core.BulkResponse;
import org.opensearch.client.opensearch.core.SearchRequest;
import org.opensearch.client.opensearch.core.SearchResponse;
import org.opensearch.client.opensearch.core.search.Hit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * OpenSearch-backed product indexing, full-text/fuzzy search, filtering, sorting, and autocomplete.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.opensearch.enabled", havingValue = "true", matchIfMissing = true)
public class OpenSearchProductSearchService implements ProductSearchService {

    private final OpenSearchClient openSearchClient;
    private final OpenSearchProperties properties;

    private volatile boolean indexVerified = false;

    @Override
    public void indexProduct(ProductResponse product) {
        try {
            ensureIndexExists();
            ProductDocument doc = ProductDocument.from(product);
            openSearchClient.index(i -> i
                    .index(properties.getIndexName())
                    .id(String.valueOf(product.getId()))
                    .document(doc)
            );
            log.debug("Indexed product {} into OpenSearch index {}", product.getId(), properties.getIndexName());
        } catch (Exception ex) {
            handleSyncError("index product " + product.getId(), ex);
        }
    }

    @Override
    public void deleteProduct(Long productId) {
        try {
            if (!indexExists()) {
                return;
            }
            openSearchClient.delete(d -> d
                    .index(properties.getIndexName())
                    .id(String.valueOf(productId))
            );
            log.debug("Deleted product {} from OpenSearch index {}", productId, properties.getIndexName());
        } catch (Exception ex) {
            handleSyncError("delete product " + productId, ex);
        }
    }

    @Override
    public long reindexAll(List<ProductResponse> products) {
        if (products == null || products.isEmpty()) {
            return 0;
        }
        try {
            ensureIndexExists();
            BulkRequest.Builder bulk = new BulkRequest.Builder();
            for (ProductResponse product : products) {
                ProductDocument doc = ProductDocument.from(product);
                bulk.operations(op -> op.index(idx -> idx
                        .index(properties.getIndexName())
                        .id(String.valueOf(product.getId()))
                        .document(doc)
                ));
            }
            BulkResponse response = openSearchClient.bulk(bulk.build());
            if (response.errors()) {
                log.warn("OpenSearch bulk reindex completed with partial item errors");
            }
            return products.size();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to reindex products in OpenSearch: " + ex.getMessage(), ex);
        }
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
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);

        try {
            ensureIndexExists();
            Query boolQuery = buildSearchQuery(query, categoryId, brand, minPrice, maxPrice);
            List<SortOptions> sortOptions = buildSortOptions(query, sortBy, sortDir);

            SearchRequest request = SearchRequest.of(s -> s
                    .index(properties.getIndexName())
                    .query(boolQuery)
                    .sort(sortOptions)
                    .from(safePage * safeSize)
                    .size(safeSize)
                    .trackTotalHits(t -> t.enabled(true))
            );

            SearchResponse<ProductDocument> response = openSearchClient.search(request, ProductDocument.class);
            List<ProductResponse> items = response.hits().hits().stream()
                    .map(Hit::source)
                    .filter(Objects::nonNull)
                    .map(ProductDocument::toProductResponse)
                    .toList();

            long total = response.hits().total() != null ? response.hits().total().value() : items.size();
            return PagedResponse.of(items, safePage, safeSize, total);
        } catch (Exception ex) {
            throw new IllegalStateException("OpenSearch product search failed: " + ex.getMessage(), ex);
        }
    }

    @Override
    public List<ProductSuggestionResponse> autocomplete(String prefix, int limit) {
        if (!StringUtils.hasText(prefix)) {
            return List.of();
        }
        int safeLimit = Math.min(Math.max(limit, 1), 20);
        String trimmed = prefix.trim();

        try {
            ensureIndexExists();
            Query suggestionQuery = Query.of(q -> q.bool(b -> b
                    .should(s -> s.match(m -> m
                            .field("name.autocomplete")
                            .query(FieldValue.of(trimmed))
                            .boost(3.0f)))
                    .should(s -> s.matchPhrasePrefix(mpp -> mpp
                            .field("name")
                            .query(trimmed)
                            .boost(2.5f)))
                    .should(s -> s.match(m -> m
                            .field("name")
                            .query(FieldValue.of(trimmed))
                            .fuzziness("AUTO")
                            .boost(1.5f)))
                    .should(s -> s.matchPhrasePrefix(mpp -> mpp
                            .field("brand")
                            .query(trimmed)
                            .boost(1.2f)))
                    .minimumShouldMatch("1")
            ));

            SearchResponse<ProductDocument> response = openSearchClient.search(s -> s
                            .index(properties.getIndexName())
                            .query(suggestionQuery)
                            .size(safeLimit),
                    ProductDocument.class
            );

            return response.hits().hits().stream()
                    .map(Hit::source)
                    .filter(Objects::nonNull)
                    .map(ProductDocument::toSuggestionResponse)
                    .toList();
        } catch (Exception ex) {
            throw new IllegalStateException("OpenSearch autocomplete failed: " + ex.getMessage(), ex);
        }
    }

    Query buildSearchQuery(
            String query,
            Long categoryId,
            String brand,
            BigDecimal minPrice,
            BigDecimal maxPrice
    ) {
        BoolQuery.Builder bool = new BoolQuery.Builder();

        if (StringUtils.hasText(query)) {
            String trimmed = query.trim();
            bool.must(m -> m.multiMatch(mm -> mm
                    .query(trimmed)
                    .fields("name^3", "brand^2", "categoryName^2", "description")
                    .fuzziness("AUTO")
                    .prefixLength(1)
                    .type(TextQueryType.BestFields)
            ));
            bool.should(s -> s.matchPhrasePrefix(mpp -> mpp
                    .field("name")
                    .query(trimmed)
                    .boost(2.0f)
            ));
        } else {
            bool.must(m -> m.matchAll(ma -> ma));
        }

        if (categoryId != null) {
            bool.filter(f -> f.term(t -> t
                    .field("categoryId")
                    .value(FieldValue.of(categoryId))
            ));
        }

        if (StringUtils.hasText(brand)) {
            bool.filter(f -> f.term(t -> t
                    .field("brand.keyword")
                    .value(FieldValue.of(brand.trim()))
                    .caseInsensitive(true)
            ));
        }

        if (minPrice != null || maxPrice != null) {
            RangeQuery.Builder range = new RangeQuery.Builder().field("price");
            if (minPrice != null) {
                range.gte(JsonData.of(minPrice.doubleValue()));
            }
            if (maxPrice != null) {
                range.lte(JsonData.of(maxPrice.doubleValue()));
            }
            bool.filter(Query.of(q -> q.range(range.build())));
        }

        return Query.of(q -> q.bool(bool.build()));
    }

    List<SortOptions> buildSortOptions(String query, String sortBy, String sortDir) {
        SortOrder order = "asc".equalsIgnoreCase(sortDir) ? SortOrder.Asc : SortOrder.Desc;
        List<SortOptions> sorts = new ArrayList<>();

        String effectiveSort = StringUtils.hasText(sortBy)
                ? sortBy.trim().toLowerCase()
                : (StringUtils.hasText(query) ? "relevance" : "createdat");

        switch (effectiveSort) {
            case "price" -> sorts.add(SortOptions.of(s -> s.field(f -> f.field("price").order(order))));
            case "name" -> sorts.add(SortOptions.of(s -> s.field(f -> f.field("name.keyword").order(order))));
            case "stockquantity", "stock" ->
                    sorts.add(SortOptions.of(s -> s.field(f -> f.field("stockQuantity").order(order))));
            case "createdat" -> sorts.add(SortOptions.of(s -> s.field(f -> f.field("createdAt").order(order))));
            case "relevance", "score" -> {
                sorts.add(SortOptions.of(s -> s.score(sc -> sc.order(SortOrder.Desc))));
                sorts.add(SortOptions.of(s -> s.field(f -> f.field("createdAt").order(SortOrder.Desc))));
            }
            default -> sorts.add(SortOptions.of(s -> s.field(f -> f.field("createdAt").order(order))));
        }
        return sorts;
    }

    public synchronized void ensureIndexExists() throws IOException {
        if (indexVerified) {
            return;
        }
        if (!indexExists()) {
            openSearchClient.indices().create(c -> c
                    .index(properties.getIndexName())
                    .settings(s -> s.analysis(a -> a
                            .filter("autocomplete_filter", tf -> tf.definition(d -> d
                                    .edgeNgram(en -> en.minGram(2).maxGram(20))))
                            .analyzer("autocomplete_analyzer", an -> an.custom(cu -> cu
                                    .tokenizer("standard")
                                    .filter("lowercase", "autocomplete_filter")))
                    ))
                    .mappings(m -> m
                            .properties("id", p -> p.long_(l -> l))
                            .properties("name", p -> p.text(t -> t
                                    .fields("keyword", kf -> kf.keyword(k -> k))
                                    .fields("autocomplete", af -> af.text(at -> at
                                            .analyzer("autocomplete_analyzer")
                                            .searchAnalyzer("standard")))))
                            .properties("description", p -> p.text(t -> t))
                            .properties("brand", p -> p.text(t -> t
                                    .fields("keyword", kf -> kf.keyword(k -> k))))
                            .properties("categoryId", p -> p.long_(l -> l))
                            .properties("categoryName", p -> p.text(t -> t
                                    .fields("keyword", kf -> kf.keyword(k -> k))))
                            .properties("price", p -> p.double_(d -> d))
                            .properties("stockQuantity", p -> p.integer(i -> i))
                            .properties("imageUrl", p -> p.keyword(k -> k))
                            .properties("createdAt", p -> p.date(d -> d))
                            .properties("updatedAt", p -> p.date(d -> d))
                    )
            );
            log.info("Created OpenSearch index '{}' with autocomplete and fuzzy search mappings", properties.getIndexName());
        }
        indexVerified = true;
    }

    private boolean indexExists() throws IOException {
        return openSearchClient.indices()
                .exists(e -> e.index(properties.getIndexName()))
                .value();
    }

    private void handleSyncError(String action, Exception ex) {
        if (properties.isFailOnError()) {
            throw new IllegalStateException("OpenSearch failed to " + action + ": " + ex.getMessage(), ex);
        }
        log.warn("OpenSearch sync skipped for [{}] (index={}): {}", action, properties.getIndexName(), ex.getMessage());
    }
}
