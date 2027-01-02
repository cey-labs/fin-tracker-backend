package com.ceylabs.fintrackerbackend.controller;

import com.ceylabs.fintrackerbackend.dto.CategoryCreateRequest;
import com.ceylabs.fintrackerbackend.dto.CategoryResponse;
import com.ceylabs.fintrackerbackend.enums.CategoryType;
import com.ceylabs.fintrackerbackend.security.CustomUserDetails;
import com.ceylabs.fintrackerbackend.service.CategoryService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    @Autowired
    private CategoryService categoryService;

    /**
     * Create a new category for the authenticated user
     */
    @PostMapping
    public ResponseEntity<CategoryResponse> createCategory(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CategoryCreateRequest request) {
        // Override userId from request with authenticated user's ID for security
        request.setUserId(userDetails.getId());
        CategoryResponse response = categoryService.createCategory(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Get all accessible categories for the authenticated user (system defaults + user's own)
     */
    @GetMapping
    public ResponseEntity<List<CategoryResponse>> getAccessibleCategories(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        List<CategoryResponse> categories = categoryService.getAccessibleCategoriesByUser(userDetails.getId());
        return ResponseEntity.ok(categories);
    }

    /**
     * Get a specific category by ID
     */
    @GetMapping("/{id}")
    public ResponseEntity<CategoryResponse> getCategoryById(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id) {
        return ResponseEntity.ok(categoryService.getCategoryById(userDetails.getId(), id));
    }

    /**
     * Update a category
     * Users can only update their own categories, not system defaults
     */
    @PutMapping("/{id}")
    public ResponseEntity<CategoryResponse> updateCategory(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody CategoryCreateRequest request) {
        CategoryResponse response = categoryService.updateCategory(userDetails.getId(), id, request);
        return ResponseEntity.ok(response);
    }

    /**
     * Delete a category
     * Users can only delete their own categories, not system defaults
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteCategory(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id) {
        categoryService.deleteCategory(userDetails.getId(), id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Get categories by type for the authenticated user
     */
    @GetMapping("/type/{categoryType}")
    public ResponseEntity<List<CategoryResponse>> getCategoriesByType(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable CategoryType categoryType) {
        List<CategoryResponse> categories = categoryService.getAccessibleCategoriesByUserAndType(
                userDetails.getId(), categoryType);
        return ResponseEntity.ok(categories);
    }

    /**
     * Get expense categories for the authenticated user
     */
    @GetMapping("/expense")
    public ResponseEntity<List<CategoryResponse>> getExpenseCategories(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        List<CategoryResponse> categories = categoryService.getExpenseCategoriesByUser(userDetails.getId());
        return ResponseEntity.ok(categories);
    }

    /**
     * Get income categories for the authenticated user
     */
    @GetMapping("/income")
    public ResponseEntity<List<CategoryResponse>> getIncomeCategories(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        List<CategoryResponse> categories = categoryService.getIncomeCategoriesByUser(userDetails.getId());
        return ResponseEntity.ok(categories);
    }

    /**
     * Get user-created categories only (excluding system defaults) for the authenticated user
     */
    @GetMapping("/custom")
    public ResponseEntity<List<CategoryResponse>> getUserCreatedCategories(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        List<CategoryResponse> categories = categoryService.getUserCreatedCategories(userDetails.getId());
        return ResponseEntity.ok(categories);
    }

    // Get system default categories
    @GetMapping("/system-defaults")
    public ResponseEntity<List<CategoryResponse>> getSystemDefaultCategories() {
        List<CategoryResponse> categories = categoryService.getSystemDefaultCategories();
        return ResponseEntity.ok(categories);
    }

    /**
     * Search categories by name for the authenticated user
     */
    @GetMapping("/search")
    public ResponseEntity<List<CategoryResponse>> searchCategories(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam String query) {
        List<CategoryResponse> categories = categoryService.searchCategoriesByName(userDetails.getId(), query);
        return ResponseEntity.ok(categories);
    }
}
