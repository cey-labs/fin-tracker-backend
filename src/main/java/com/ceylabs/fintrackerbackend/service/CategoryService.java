package com.ceylabs.fintrackerbackend.service;

import com.ceylabs.fintrackerbackend.dto.CategoryCreateRequest;
import com.ceylabs.fintrackerbackend.dto.CategoryResponse;
import com.ceylabs.fintrackerbackend.enums.CategoryType;
import com.ceylabs.fintrackerbackend.exception.ItemAccessDeniedException;
import com.ceylabs.fintrackerbackend.exception.ItemNotFoundException;
import com.ceylabs.fintrackerbackend.model.Category;
import com.ceylabs.fintrackerbackend.model.User;
import com.ceylabs.fintrackerbackend.repository.CategoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class CategoryService {

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private UserService userService;

    // Create a new category
    @Transactional
    public CategoryResponse createCategory(CategoryCreateRequest request) {
        // Validate user exists
        User user = userService.getUserById(request.getUserId())
                .orElseThrow(() -> new IllegalStateException("User with ID " + request.getUserId() + " does not exist"));

        // Check for duplicate category name for this user
        if (categoryRepository.existsByNameAndUserId(request.getName(), request.getUserId())) {
            throw new IllegalStateException("Category with name '" + request.getName() + "' already exists for this user");
        }

        // Create category entity
        Category category = new Category();
        category.setUser(user);
        category.setName(request.getName());
        category.setCategoryType(request.getCategoryType());
        category.setColor(request.getColor());
        category.setIcon(request.getIcon());
        category.setIsSystemDefault(false); // User-created categories are not system defaults

        // Save category
        Category savedCategory = categoryRepository.save(category);

        return mapToResponse(savedCategory);
    }

    // Update an existing category
    @Transactional
    public CategoryResponse updateCategory(Long userId, Long categoryId, CategoryCreateRequest request) {
        Category category = findOwnedCategory(userId, categoryId);

        // Prevent updating system default categories
        if (category.getIsSystemDefault()) {
            throw new IllegalStateException("Cannot update system default categories");
        }

        // Check for duplicate name (excluding current category)
        Optional<Category> existingCategory = categoryRepository.findByNameAndUserId(request.getName(), userId);
        if (existingCategory.isPresent() && !existingCategory.get().getId().equals(categoryId)) {
            throw new IllegalStateException("Category with name '" + request.getName() + "' already exists for this user");
        }

        // Update fields
        category.setName(request.getName());
        category.setCategoryType(request.getCategoryType());
        category.setColor(request.getColor());
        category.setIcon(request.getIcon());

        // Save updated category
        Category updatedCategory = categoryRepository.save(category);

        return mapToResponse(updatedCategory);
    }

    // Delete a category
    @Transactional
    public void deleteCategory(Long userId, Long categoryId) {
        Category category = findOwnedCategory(userId, categoryId);

        // Prevent deleting system default categories
        if (category.getIsSystemDefault()) {
            throw new IllegalStateException("Cannot delete system default categories");
        }

        // Note: Related financial records will have their category set to null
        // This is handled by the database (if ON DELETE SET NULL is configured)
        // Or you can manually update records here

        categoryRepository.delete(category);
    }

    // Get category by ID (the user's own, or a system category)
    @Transactional(readOnly = true)
    public CategoryResponse getCategoryById(Long userId, Long categoryId) {
        return mapToResponse(findAccessibleCategory(userId, categoryId));
    }

    // Find a category that the user may see: their own, or a system category
    private Category findAccessibleCategory(Long userId, Long categoryId) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ItemNotFoundException("Category with ID " + categoryId + " does not exist"));
        if (!category.isAccessibleBy(userId)) {
            throw new ItemAccessDeniedException("You do not have access to category " + categoryId);
        }
        return category;
    }

    // Find a category that the user may change: only their own, since system categories are shared
    private Category findOwnedCategory(Long userId, Long categoryId) {
        Category category = findAccessibleCategory(userId, categoryId);
        if (category.getUser() == null) {
            throw new ItemAccessDeniedException("System categories cannot be changed");
        }
        return category;
    }

    // Get all categories by user (including system defaults)
    public List<CategoryResponse> getAccessibleCategoriesByUser(Long userId) {
        return categoryRepository.findAccessibleCategoriesByUser(userId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Get categories by user and type
    public List<CategoryResponse> getAccessibleCategoriesByUserAndType(Long userId, CategoryType categoryType) {
        return categoryRepository.findAccessibleCategoriesByUserAndType(userId, categoryType).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Get expense categories by user
    public List<CategoryResponse> getExpenseCategoriesByUser(Long userId) {
        return categoryRepository.findExpenseCategoriesByUser(userId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Get income categories by user
    public List<CategoryResponse> getIncomeCategoriesByUser(Long userId) {
        return categoryRepository.findIncomeCategoriesByUser(userId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Get user-created categories only
    public List<CategoryResponse> getUserCreatedCategories(Long userId) {
        return categoryRepository.findByUserIdAndIsSystemDefaultFalse(userId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Get system default categories
    public List<CategoryResponse> getSystemDefaultCategories() {
        return categoryRepository.findByIsSystemDefaultTrue().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Search categories by name
    public List<CategoryResponse> searchCategoriesByName(Long userId, String searchTerm) {
        return categoryRepository.findByUserIdAndNameContainingIgnoreCase(userId, searchTerm).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Helper method: Map entity to response DTO
    public CategoryResponse mapToResponse(Category category) {
        CategoryResponse response = new CategoryResponse();
        response.setId(category.getId());
        response.setUserId(category.getUser() != null ? category.getUser().getId() : null);
        response.setName(category.getName());
        response.setCategoryType(category.getCategoryType());
        response.setColor(category.getColor());
        response.setIcon(category.getIcon());
        response.setCreatedDate(category.getCreatedDate());
        response.setIsSystemDefault(category.getIsSystemDefault());
        return response;
    }
}
