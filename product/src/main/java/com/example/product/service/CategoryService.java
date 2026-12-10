package com.example.product.service;

import com.example.product.config.CacheNames;
import com.example.product.dto.CategoryRequest;
import com.example.product.dto.CategoryResponse;
import com.example.product.entity.Category;
import com.example.product.exception.BadRequestException;
import com.example.product.exception.DuplicateResourceException;
import com.example.product.exception.ResourceNotFoundException;
import com.example.product.repository.CategoryRepository;
import com.example.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;

    @Transactional(readOnly = true)
    @Cacheable(value = CacheNames.CATEGORIES, key = "'all'")
    public List<CategoryResponse> getAll() {
        List<CategoryResponse> results = new ArrayList<>();
        for (Category category : categoryRepository.findAll(Sort.by(Sort.Direction.ASC, "name"))) {
            results.add(CategoryResponse.from(category));
        }
        return results;
    }

    @Transactional(readOnly = true)
    @Cacheable(value = CacheNames.CATEGORY_BY_ID, key = "#id")
    public CategoryResponse getById(Long id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + id));
        return CategoryResponse.from(category);
    }

    @Transactional
    @CacheEvict(value = CacheNames.CATEGORIES, allEntries = true)
    public CategoryResponse create(CategoryRequest request) {
        String normalizedName = request.getName().trim();
        if (categoryRepository.existsByNameIgnoreCase(normalizedName)) {
            throw new DuplicateResourceException("Category already exists with name: " + normalizedName);
        }
        Category category = Category.builder()
                .name(normalizedName)
                .description(request.getDescription())
                .build();
        return CategoryResponse.from(categoryRepository.save(category));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheNames.CATEGORIES, allEntries = true),
            @CacheEvict(value = CacheNames.CATEGORY_BY_ID, key = "#id"),
            @CacheEvict(value = CacheNames.PRODUCT_BY_ID, allEntries = true),
            @CacheEvict(value = CacheNames.PRODUCT_LISTINGS, allEntries = true)
    })
    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + id));

        String normalizedName = request.getName().trim();
        if (categoryRepository.existsByNameIgnoreCaseAndIdNot(normalizedName, id)) {
            throw new DuplicateResourceException("Category already exists with name: " + normalizedName);
        }

        category.setName(normalizedName);
        category.setDescription(request.getDescription());
        return CategoryResponse.from(categoryRepository.save(category));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheNames.CATEGORIES, allEntries = true),
            @CacheEvict(value = CacheNames.CATEGORY_BY_ID, key = "#id")
    })
    public void delete(Long id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + id));
        if (productRepository.existsByCategoryId(id)) {
            throw new BadRequestException("Cannot delete category with existing products");
        }
        categoryRepository.delete(category);
    }
}
