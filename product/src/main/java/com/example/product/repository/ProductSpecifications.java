package com.example.product.repository;

import com.example.product.entity.Product;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;

/**
 * Reusable JPA Specifications for filtering product catalog queries.
 */
public final class ProductSpecifications {

    private ProductSpecifications() {
    }

    public static Specification<Product> withFilters(
            Long categoryId,
            String brand,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String keyword
    ) {
        return Specification.where(hasCategoryId(categoryId))
                .and(hasBrand(brand))
                .and(hasMinPrice(minPrice))
                .and(hasMaxPrice(maxPrice))
                .and(matchesKeyword(keyword));
    }

    private static Specification<Product> hasCategoryId(Long categoryId) {
        return (root, query, cb) -> categoryId == null
                ? null
                : cb.equal(root.get("category").get("id"), categoryId);
    }

    private static Specification<Product> hasBrand(String brand) {
        return (root, query, cb) -> (brand == null || brand.isBlank())
                ? null
                : cb.equal(cb.lower(root.get("brand")), brand.trim().toLowerCase());
    }

    private static Specification<Product> hasMinPrice(BigDecimal minPrice) {
        return (root, query, cb) -> minPrice == null
                ? null
                : cb.greaterThanOrEqualTo(root.get("price"), minPrice);
    }

    private static Specification<Product> hasMaxPrice(BigDecimal maxPrice) {
        return (root, query, cb) -> maxPrice == null
                ? null
                : cb.lessThanOrEqualTo(root.get("price"), maxPrice);
    }

    private static Specification<Product> matchesKeyword(String keyword) {
        return (root, query, cb) -> {
            if (keyword == null || keyword.isBlank()) {
                return null;
            }
            String pattern = "%" + keyword.trim().toLowerCase() + "%";
            return cb.or(
                    cb.like(cb.lower(root.get("name")), pattern),
                    cb.like(cb.lower(root.get("description")), pattern),
                    cb.like(cb.lower(root.get("brand")), pattern)
            );
        };
    }
}
