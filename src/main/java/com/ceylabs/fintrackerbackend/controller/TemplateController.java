package com.ceylabs.fintrackerbackend.controller;

import com.ceylabs.fintrackerbackend.dto.FinancialRecordResponse;
import com.ceylabs.fintrackerbackend.dto.TemplateCreateRequest;
import com.ceylabs.fintrackerbackend.dto.TemplateResponse;
import com.ceylabs.fintrackerbackend.enums.RecordType;
import com.ceylabs.fintrackerbackend.security.CustomUserDetails;
import com.ceylabs.fintrackerbackend.service.TemplateService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/templates")
public class TemplateController {

    @Autowired
    private TemplateService templateService;

    /**
     * Create a new template for the authenticated user
     */
    @PostMapping
    public ResponseEntity<TemplateResponse> createTemplate(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody TemplateCreateRequest request) {
        // Override userId from request with authenticated user's ID for security
        request.setUserId(userDetails.getId());
        TemplateResponse response = templateService.createTemplate(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Get all templates for the authenticated user
     */
    @GetMapping
    public ResponseEntity<List<TemplateResponse>> getTemplates(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        List<TemplateResponse> templates = templateService.getTemplatesByUser(userDetails.getId());
        return ResponseEntity.ok(templates);
    }

    /**
     * Get a specific template by ID
     */
    @GetMapping("/{id}")
    public ResponseEntity<TemplateResponse> getTemplateById(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id) {
        return ResponseEntity.ok(templateService.getTemplateById(userDetails.getId(), id));
    }

    /**
     * Update a template
     */
    @PutMapping("/{id}")
    public ResponseEntity<TemplateResponse> updateTemplate(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody TemplateCreateRequest request) {
        TemplateResponse response = templateService.updateTemplate(userDetails.getId(), id, request);
        return ResponseEntity.ok(response);
    }

    /**
     * Delete a template
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTemplate(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id) {
        templateService.deleteTemplate(userDetails.getId(), id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Get templates by record type for the authenticated user
     */
    @GetMapping("/type/{recordType}")
    public ResponseEntity<List<TemplateResponse>> getTemplatesByType(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable RecordType recordType) {
        List<TemplateResponse> templates = templateService.getTemplatesByUserAndType(
                userDetails.getId(), recordType);
        return ResponseEntity.ok(templates);
    }

    /**
     * Search templates by name for the authenticated user
     */
    @GetMapping("/search")
    public ResponseEntity<List<TemplateResponse>> searchTemplates(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam String query) {
        List<TemplateResponse> templates = templateService.searchTemplatesByName(userDetails.getId(), query);
        return ResponseEntity.ok(templates);
    }

    /**
     * Get template usage count
     */
    @GetMapping("/{id}/usage-count")
    public ResponseEntity<Long> getTemplateUsageCount(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id) {
        Long usageCount = templateService.getTemplateUsageCount(userDetails.getId(), id);
        return ResponseEntity.ok(usageCount);
    }

    /**
     * Create a financial record from a template
     */
    @PostMapping("/{id}/use")
    public ResponseEntity<FinancialRecordResponse> createRecordFromTemplate(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @RequestParam(required = false) BigDecimal amount,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate recordDate,
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) Long toAccountId) {
        FinancialRecordResponse response = templateService.createRecordFromTemplate(
                userDetails.getId(), id, amount, recordDate, accountId, toAccountId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
