package com.ceylabs.fintrackerbackend.dto;

import com.ceylabs.fintrackerbackend.enums.RecordType;

import java.math.BigDecimal;

public record CategoryTotal(String currency, Long categoryId, String categoryName, String color, RecordType recordType,
                            BigDecimal total) {
}
