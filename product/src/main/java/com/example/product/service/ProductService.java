package com.example.product.service;

import com.example.product.config.CacheNames;
import com.example.product.dto.PagedResponse;
import com.example.product.dto.ProductRequest;
import com.example.product.dto.ProductResponse;
import com.example.product.entity.Category;
import com.example.product.entity.Product;
import com.example.product.exception.BadRequestException;
import com.example.product.exception.InsufficientStockException;
import com.example.product.exception.ResourceNotFoundException;
import com.example.product.repository.CategoryRepository;
import com.example.product.repository.ProductRepository;
import com.example.product.repository.ProductSpecifications;
import com.example.product.search.ProductSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ProductService {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "id", "name", "price", "brand", "stockQuantity", "createdAt", "updatedAt"
    );

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final FileStorageService fileStorageService;
    private final ProductSearchService productSearchService;

    @Transactional(readOnly = true)
    @Cacheable(
            value = CacheNames.PRODUCT_LISTINGS,
            key = "T(String).format('%s:%s:%s:%s:%s:%d:%d:%s:%s', "
                    + "#categoryId, "
                    + "#brand != null ? #brand.trim().toLowerCase() : '', "
                    + "#minPrice, "
                    + "#maxPrice, "
                    + "#keyword != null ? #keyword.trim().toLowerCase() : '', "
                    + "#page, #size, #sortBy, #sortDir)"
    )
    public PagedResponse<ProductResponse> browse(
            Long categoryId,
            String brand,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String keyword,
            int page,
            int size,
            String sortBy,
            String sortDir
    ) {
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new BadRequestException("minPrice cannot be greater than maxPrice");
        }

        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String resolvedSort = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "createdAt";
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(direction, resolvedSort));

        Page<ProductResponse> resultPage = productRepository
                .findAll(ProductSpecifications.withFilters(categoryId, brand, minPrice, maxPrice, keyword), pageable)
                .map(ProductResponse::from);

        return PagedResponse.from(resultPage);
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheNames.PRODUCT_BY_ID, key = "#id")
    public ProductResponse getById(Long id) {
        Product product = findProductWithCategory(id);
        return ProductResponse.from(product);
    }

    @Transactional
    @Caching(
            put = @CachePut(value = CacheNames.PRODUCT_BY_ID, key = "#result.id"),
            evict = @CacheEvict(value = CacheNames.PRODUCT_LISTINGS, allEntries = true)
    )
    public ProductResponse create(ProductRequest request) {
        Category category = findCategory(request.getCategoryId());
        Product product = Product.builder()
                .name(request.getName().trim())
                .description(request.getDescription())
                .price(request.getPrice())
                .brand(request.getBrand().trim())
                .stockQuantity(request.getStockQuantity())
                .imageUrl(request.getImageUrl())
                .category(category)
                .build();

        Product saved = productRepository.save(product);
        ProductResponse response = ProductResponse.from(saved);
        productSearchService.indexProduct(response);
        return response;
    }

    @Transactional
    @Caching(
            put = @CachePut(value = CacheNames.PRODUCT_BY_ID, key = "#id"),
            evict = @CacheEvict(value = CacheNames.PRODUCT_LISTINGS, allEntries = true)
    )
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = findProductWithCategory(id);
        Category category = findCategory(request.getCategoryId());

        product.setName(request.getName().trim());
        product.setDescription(request.getDescription());
        product.setPrice(request.getPrice());
        product.setBrand(request.getBrand().trim());
        product.setStockQuantity(request.getStockQuantity());
        if (request.getImageUrl() != null) {
            product.setImageUrl(request.getImageUrl());
        }
        product.setCategory(category);

        Product saved = productRepository.save(product);
        ProductResponse response = ProductResponse.from(saved);
        productSearchService.indexProduct(response);
        return response;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheNames.PRODUCT_BY_ID, key = "#id"),
            @CacheEvict(value = CacheNames.PRODUCT_LISTINGS, allEntries = true)
    })
    public void delete(Long id) {
        Product product = findProductWithCategory(id);
        String oldImageUrl = product.getImageUrl();
        productRepository.delete(product);
        productSearchService.deleteProduct(id);
        fileStorageService.deleteLocalImageIfExists(oldImageUrl);
    }

    @Transactional
    @Caching(
            put = @CachePut(value = CacheNames.PRODUCT_BY_ID, key = "#id"),
            evict = @CacheEvict(value = CacheNames.PRODUCT_LISTINGS, allEntries = true)
    )
    public ProductResponse uploadImage(Long id, MultipartFile file) {
        Product product = findProductWithCategory(id);
        String previousImageUrl = product.getImageUrl();
        String newImageUrl = fileStorageService.storeProductImage(file);

        product.setImageUrl(newImageUrl);
        Product saved = productRepository.save(product);
        ProductResponse response = ProductResponse.from(saved);
        productSearchService.indexProduct(response);
        fileStorageService.deleteLocalImageIfExists(previousImageUrl);
        return response;
    }

    @Transactional
    @Caching(
            put = @CachePut(value = CacheNames.PRODUCT_BY_ID, key = "#id"),
            evict = @CacheEvict(value = CacheNames.PRODUCT_LISTINGS, allEntries = true)
    )
    public ProductResponse reserveStock(Long id, int quantity) {
        int updated = productRepository.decrementStock(id, quantity);
        if (updated == 0) {
            Product existing = findProductWithCategory(id);
            throw new InsufficientStockException(
                    "Insufficient stock for product " + existing.getId()
                            + ": requested=" + quantity + ", available=" + existing.getStockQuantity()
            );
        }
        ProductResponse updatedProduct = ProductResponse.from(findProductWithCategory(id));
        productSearchService.indexProduct(updatedProduct);
        return updatedProduct;
    }

    @Transactional
    @Caching(
            put = @CachePut(value = CacheNames.PRODUCT_BY_ID, key = "#id"),
            evict = @CacheEvict(value = CacheNames.PRODUCT_LISTINGS, allEntries = true)
    )
    public ProductResponse releaseStock(Long id, int quantity) {
        int updated = productRepository.incrementStock(id, quantity);
        if (updated == 0) {
            throw new ResourceNotFoundException("Product not found with id: " + id);
        }
        ProductResponse updatedProduct = ProductResponse.from(findProductWithCategory(id));
        productSearchService.indexProduct(updatedProduct);
        return updatedProduct;
    }

    @Transactional(readOnly = true)
    public long reindexAllProducts() {
        List<ProductResponse> allProducts = productRepository.findAllWithCategory().stream()
                .map(ProductResponse::from)
                .toList();
        return productSearchService.reindexAll(allProducts);
    }

    private Product findProductWithCategory(Long id) {
        return productRepository.findWithCategoryById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + id));
    }

    private Category findCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + categoryId));
    }
}
