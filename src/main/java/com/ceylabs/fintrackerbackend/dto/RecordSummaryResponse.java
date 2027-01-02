package com.ceylabs.fintrackerbackend.dto;

import java.util.List;

/**
 * Totals for a date range, without transfers and the accounts that are excluded from statistics.
 * Every total is for one currency, because amounts in different currencies can't be added up.
 *
 * @param totals        income and expenses per currency; a type or currency without records is left out
 * @param categories    income and expenses per category, largest first; records without a category are left out
 * @param dailyExpenses only the days that have expenses, in date order
 */
public record RecordSummaryResponse(List<TypeTotal> totals, List<CategoryTotal> categories,
                                    List<DailyTotal> dailyExpenses) {
}
