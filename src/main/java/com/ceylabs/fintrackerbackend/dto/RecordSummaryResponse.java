package com.ceylabs.fintrackerbackend.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Totals for a date range, without the accounts that are excluded from statistics.
 * Amounts are added up as they are, without converting currencies.
 *
 * @param categories    income and expenses per category, largest first; records without a category are left out
 * @param dailyExpenses only the days that have expenses, in date order
 */
public record RecordSummaryResponse(BigDecimal totalIncome, long incomeCount,
                                    BigDecimal totalExpense, long expenseCount,
                                    List<CategoryTotal> categories, List<DailyTotal> dailyExpenses) {
}
