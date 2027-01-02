package com.ceylabs.fintrackerbackend.service;

import com.ceylabs.fintrackerbackend.dto.FinancialRecordCreateRequest;
import com.ceylabs.fintrackerbackend.dto.FinancialRecordResponse;
import com.ceylabs.fintrackerbackend.dto.FinancialRecordUpdateRequest;
import com.ceylabs.fintrackerbackend.dto.LabelResponse;
import com.ceylabs.fintrackerbackend.dto.PageResponse;
import com.ceylabs.fintrackerbackend.dto.RecordSummaryResponse;
import com.ceylabs.fintrackerbackend.enums.RecordType;
import com.ceylabs.fintrackerbackend.exception.ItemAccessDeniedException;
import com.ceylabs.fintrackerbackend.exception.ItemNotFoundException;
import com.ceylabs.fintrackerbackend.model.*;
import com.ceylabs.fintrackerbackend.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class FinancialRecordService {

    // The ID comes last so that records with the same date and time never swap between pages
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "recordDate", "recordTime", "id");

    @Autowired
    private FinancialRecordRepository financialRecordRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private LabelRepository labelRepository;

    @Autowired
    private TemplateRepository templateRepository;

    @Autowired
    private UserService userService;

    // Create a new financial record with automatic balance updates
    @Transactional
    public FinancialRecordResponse createRecord(FinancialRecordCreateRequest request) {
        userService.lockForBalanceChange(request.getUserId());

        // Validate user exists
        User user = userService.getUserById(request.getUserId())
                .orElseThrow(() -> new IllegalStateException("User with ID " + request.getUserId() + " does not exist"));

        // Validate account exists
        Account account = accountRepository.findById(request.getAccountId())
                .orElseThrow(() -> new IllegalStateException("Account with ID " + request.getAccountId() + " does not exist"));

        // Validate account belongs to user
        if (!account.getUser().getId().equals(request.getUserId())) {
            throw new IllegalStateException("Account does not belong to the specified user");
        }

        // Validate transfer-specific fields
        Account toAccount = null;
        if (request.getRecordType() == RecordType.TRANSFER) {
            if (request.getToAccountId() == null) {
                throw new IllegalStateException("To account is required for transfer records");
            }
            toAccount = accountRepository.findById(request.getToAccountId())
                    .orElseThrow(() -> new IllegalStateException("To account with ID " + request.getToAccountId() + " does not exist"));

            // Validate to-account belongs to same user
            if (!toAccount.getUser().getId().equals(request.getUserId())) {
                throw new IllegalStateException("To account does not belong to the specified user");
            }

            if (account.getId().equals(toAccount.getId())) {
                throw new IllegalStateException("Cannot transfer to the same account");
            }
            requireSameCurrency(account, toAccount);
        }

        // Validate category if provided
        Category category = null;
        if (request.getCategoryId() != null) {
            category = categoryRepository.findById(request.getCategoryId())
                    .filter(c -> c.isAccessibleBy(user.getId()))
                    .orElseThrow(() -> new IllegalStateException("Category with ID " + request.getCategoryId() + " does not exist"));
        }

        // Validate labels if provided
        Set<Label> labels = new HashSet<>();
        if (request.getLabelIds() != null && !request.getLabelIds().isEmpty()) {
            labels = request.getLabelIds().stream()
                    .map(labelId -> labelRepository.findById(labelId)
                            .filter(l -> l.getUser().getId().equals(user.getId()))
                            .orElseThrow(() -> new IllegalStateException("Label with ID " + labelId + " does not exist")))
                    .collect(Collectors.toSet());
        }

        // Create the financial record entity
        FinancialRecord record = new FinancialRecord();
        record.setUser(user);
        record.setAccount(account);
        record.setAmount(request.getAmount());
        record.setCurrency(currencyOf(account, request.getCurrency()));
        record.setRecordType(request.getRecordType());
        record.setCategory(category);
        record.setLabels(labels);
        record.setNote(request.getNote());
        record.setPayer(request.getPayer());
        record.setPaymentType(request.getPaymentType());
        record.setPaymentStatus(request.getPaymentStatus());
        record.setRecordDate(request.getRecordDate());
        record.setRecordTime(request.getRecordTime());
        record.setToAccount(toAccount);
        record.setCreatedFromTemplate(request.getCreatedFromTemplate());
        record.setTemplateId(request.getTemplateId());
        record.setCanCreateTemplate(request.getCanCreateTemplate());

        // Update account balances based on record type
        updateAccountBalances(record, account, toAccount, true);

        // Save the record
        FinancialRecord savedRecord = financialRecordRepository.save(record);

        return mapToResponse(savedRecord);
    }

    // Update an existing financial record
    @Transactional
    public FinancialRecordResponse updateRecord(Long userId, Long recordId, FinancialRecordUpdateRequest request) {
        userService.lockForBalanceChange(userId);
        FinancialRecord record = findOwnedRecord(userId, recordId);

        // Store old values for balance adjustment
        BigDecimal oldAmount = record.getAmount();
        RecordType oldRecordType = record.getRecordType();
        Account oldFromAccount = record.getAccount();
        Account oldToAccount = record.getToAccount();

        // Rollback old balance changes
        updateAccountBalances(record, oldFromAccount, oldToAccount, false);

        // Update fields if provided
        if (request.getAccountId() != null) {
            Account account = accountRepository.findById(request.getAccountId())
                    .filter(a -> a.getUser().getId().equals(userId))
                    .orElseThrow(() -> new IllegalStateException("Account with ID " + request.getAccountId() + " does not exist"));
            record.setAccount(account);
        }
        if (request.getAmount() != null) {
            record.setAmount(request.getAmount());
        }
        record.setCurrency(currencyOf(record.getAccount(), request.getCurrency()));
        if (request.getRecordType() != null) {
            record.setRecordType(request.getRecordType());
        }
        if (request.getCategoryId() != null) {
            Category category = categoryRepository.findById(request.getCategoryId())
                    .filter(c -> c.isAccessibleBy(userId))
                    .orElseThrow(() -> new IllegalStateException("Category with ID " + request.getCategoryId() + " does not exist"));
            record.setCategory(category);
        }
        if (request.getLabelIds() != null) {
            Set<Label> labels = request.getLabelIds().stream()
                    .map(labelId -> labelRepository.findById(labelId)
                            .filter(l -> l.getUser().getId().equals(userId))
                            .orElseThrow(() -> new IllegalStateException("Label with ID " + labelId + " does not exist")))
                    .collect(Collectors.toSet());
            record.setLabels(labels);
        }
        if (request.getNote() != null) {
            record.setNote(request.getNote());
        }
        if (request.getPayer() != null) {
            record.setPayer(request.getPayer());
        }
        if (request.isPaymentTypeProvided()) {
            record.setPaymentType(request.getPaymentType());
        }
        if (request.getPaymentStatus() != null) {
            record.setPaymentStatus(request.getPaymentStatus());
        }
        if (request.getRecordDate() != null) {
            record.setRecordDate(request.getRecordDate());
        }
        if (request.getRecordTime() != null) {
            record.setRecordTime(request.getRecordTime());
        }
        if (request.getToAccountId() != null) {
            Account toAccount = accountRepository.findById(request.getToAccountId())
                    .filter(a -> a.getUser().getId().equals(userId))
                    .orElseThrow(() -> new IllegalStateException("To account with ID " + request.getToAccountId() + " does not exist"));
            record.setToAccount(toAccount);
        }
        if (request.getCanCreateTemplate() != null) {
            record.setCanCreateTemplate(request.getCanCreateTemplate());
        }

        clearFieldsOfPreviousType(record, oldRecordType, request);
        if (record.getRecordType() == RecordType.TRANSFER && record.getToAccount() != null
                && record.getAccount().getId().equals(record.getToAccount().getId())) {
            throw new IllegalStateException("Cannot transfer to the same account");
        }
        if (record.getRecordType() == RecordType.TRANSFER && record.getToAccount() != null) {
            requireSameCurrency(record.getAccount(), record.getToAccount());
        }

        // Apply new balance changes
        updateAccountBalances(record, record.getAccount(), record.getToAccount(), true);

        // Save updated record
        FinancialRecord updatedRecord = financialRecordRepository.save(record);

        return mapToResponse(updatedRecord);
    }

    // Delete a financial record and rollback balance changes
    @Transactional
    public void deleteRecord(Long userId, Long recordId) {
        userService.lockForBalanceChange(userId);
        FinancialRecord record = findOwnedRecord(userId, recordId);

        // Rollback balance changes
        updateAccountBalances(record, record.getAccount(), record.getToAccount(), false);

        financialRecordRepository.delete(record);
    }

    // Get record by ID
    @Transactional(readOnly = true)
    public FinancialRecordResponse getRecordById(Long userId, Long recordId) {
        return mapToResponse(findOwnedRecord(userId, recordId));
    }

    // Find a record that belongs to the user
    private FinancialRecord findOwnedRecord(Long userId, Long recordId) {
        FinancialRecord record = financialRecordRepository.findById(recordId)
                .orElseThrow(() -> new ItemNotFoundException("Financial record with ID " + recordId + " does not exist"));
        if (!record.getUser().getId().equals(userId)) {
            throw new ItemAccessDeniedException("You do not have access to record " + recordId);
        }
        return record;
    }

    // Get one page of a user's records, newest first. Filters that are null are ignored, and so is a blank search.
    @Transactional(readOnly = true)
    public PageResponse<FinancialRecordResponse> getRecordPage(Long userId, Long accountId, Long categoryId,
                                                               RecordType recordType, LocalDate startDate,
                                                               LocalDate endDate, String search, int page, int size) {
        String searchText = search == null || search.isBlank() ? null : search.strip();
        Page<FinancialRecord> records = financialRecordRepository.findPage(userId, accountId, categoryId, recordType,
                startDate, endDate, searchText, PageRequest.of(page, size, NEWEST_FIRST));
        return new PageResponse<>(records.map(this::mapToResponse).getContent(), page, size,
                records.getTotalElements(), records.getTotalPages());
    }

    // Get income and expense totals for a date range
    @Transactional(readOnly = true)
    public RecordSummaryResponse getSummary(Long userId, LocalDate startDate, LocalDate endDate) {
        return new RecordSummaryResponse(
                financialRecordRepository.getTotalsByType(userId, startDate, endDate),
                financialRecordRepository.getTotalsByCategory(userId, startDate, endDate),
                financialRecordRepository.getDailyExpenses(userId, startDate, endDate));
    }

    // Get all records by user
    public List<FinancialRecordResponse> getRecordsByUser(Long userId) {
        return financialRecordRepository.findByUserId(userId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Get records by user and date range
    public List<FinancialRecordResponse> getRecordsByUserAndDateRange(Long userId, LocalDate startDate, LocalDate endDate) {
        return financialRecordRepository.findByUserIdAndRecordDateBetween(userId, startDate, endDate).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Get records by account
    public List<FinancialRecordResponse> getRecordsByAccount(Long userId, Long accountId) {
        return financialRecordRepository.findByUserIdAndAccountId(userId, accountId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Get records by category
    public List<FinancialRecordResponse> getRecordsByCategory(Long userId, Long categoryId) {
        return financialRecordRepository.findByUserIdAndCategoryId(userId, categoryId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Get records by record type
    public List<FinancialRecordResponse> getRecordsByType(Long userId, RecordType recordType) {
        return financialRecordRepository.findByUserIdAndRecordType(userId, recordType).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    // Helper method: A record changes the balance by its plain amount, so it must be in its account's currency
    private String currencyOf(Account account, String requestedCurrency) {
        if (requestedCurrency != null && !requestedCurrency.equalsIgnoreCase(account.getCurrency())) {
            throw new IllegalStateException("Records of account '" + account.getName() + "' must be in "
                    + account.getCurrency());
        }
        return account.getCurrency();
    }

    // Helper method: Transfers add the same amount that they subtract
    private void requireSameCurrency(Account account, Account toAccount) {
        if (!account.getCurrency().equalsIgnoreCase(toAccount.getCurrency())) {
            throw new IllegalStateException("Cannot transfer between accounts with different currencies ("
                    + account.getCurrency() + " and " + toAccount.getCurrency() + ")");
        }
    }

    // Helper method: When the record type changes, drop values that only applied to the old type
    private void clearFieldsOfPreviousType(FinancialRecord record, RecordType oldRecordType,
                                           FinancialRecordUpdateRequest request) {
        if (record.getRecordType() != RecordType.TRANSFER) {
            record.setToAccount(null);
        } else if (oldRecordType != RecordType.TRANSFER) {
            if (request.getCategoryId() == null) {
                record.setCategory(null);
            }
            if (request.getPayer() == null) {
                record.setPayer(null);
            }
            if (request.getPaymentType() == null) {
                record.setPaymentType(null);
            }
        }
    }

    // Helper method: Update account balances based on record type
    private void updateAccountBalances(FinancialRecord record, Account fromAccount, Account toAccount, boolean isCreating) {
        BigDecimal amount = record.getAmount();
        RecordType recordType = record.getRecordType();

        // If deleting/rolling back, reverse the operation
        int multiplier = isCreating ? 1 : -1;

        switch (recordType) {
            case EXPENSE:
                // Expense reduces account balance
                fromAccount.setBalance(fromAccount.getBalance().subtract(amount.multiply(BigDecimal.valueOf(multiplier))));
                accountRepository.save(fromAccount);
                break;

            case INCOME:
                // Income increases account balance
                fromAccount.setBalance(fromAccount.getBalance().add(amount.multiply(BigDecimal.valueOf(multiplier))));
                accountRepository.save(fromAccount);
                break;

            case TRANSFER:
                // Transfer: debit from one account, credit to another
                if (toAccount == null) {
                    throw new IllegalStateException("To account is required for transfer records");
                }
                fromAccount.setBalance(fromAccount.getBalance().subtract(amount.multiply(BigDecimal.valueOf(multiplier))));
                toAccount.setBalance(toAccount.getBalance().add(amount.multiply(BigDecimal.valueOf(multiplier))));
                accountRepository.save(fromAccount);
                accountRepository.save(toAccount);
                break;
        }
    }

    // Helper method: Map entity to response DTO
    public FinancialRecordResponse mapToResponse(FinancialRecord record) {
        FinancialRecordResponse response = new FinancialRecordResponse();
        response.setId(record.getId());
        response.setUserId(record.getUser().getId());
        response.setAccountId(record.getAccount().getId());
        response.setAccountName(record.getAccount().getName());
        response.setAmount(record.getAmount());
        response.setCurrency(record.getCurrency());
        response.setRecordType(record.getRecordType());

        if (record.getCategory() != null) {
            response.setCategoryId(record.getCategory().getId());
            response.setCategoryName(record.getCategory().getName());
        }

        // Map labels to LabelResponse
        Set<LabelResponse> labelResponses = record.getLabels().stream()
                .map(this::mapLabelToResponse)
                .collect(Collectors.toSet());
        response.setLabels(labelResponses);

        response.setNote(record.getNote());
        response.setPayer(record.getPayer());
        response.setPaymentType(record.getPaymentType());
        response.setPaymentStatus(record.getPaymentStatus());
        response.setRecordDate(record.getRecordDate());
        response.setRecordTime(record.getRecordTime());
        response.setCreatedDate(record.getCreatedDate());
        response.setUpdatedDate(record.getUpdatedDate());

        if (record.getToAccount() != null) {
            response.setToAccountId(record.getToAccount().getId());
            response.setToAccountName(record.getToAccount().getName());
        }

        response.setCreatedFromTemplate(record.getCreatedFromTemplate());
        response.setTemplateId(record.getTemplateId());

        // Get template name if created from template
        if (record.getTemplateId() != null) {
            templateRepository.findById(record.getTemplateId()).ifPresent(template ->
                response.setTemplateName(template.getName())
            );
        }

        response.setCanCreateTemplate(record.getCanCreateTemplate());

        return response;
    }

    // Helper method: Map Label entity to LabelResponse
    private LabelResponse mapLabelToResponse(Label label) {
        LabelResponse response = new LabelResponse();
        response.setId(label.getId());
        response.setUserId(label.getUser().getId());
        response.setName(label.getName());
        response.setColor(label.getColor());
        response.setCreatedDate(label.getCreatedDate());
        return response;
    }
}
