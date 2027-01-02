package com.ceylabs.fintrackerbackend.dto;

import com.ceylabs.fintrackerbackend.enums.RecordType;

import java.math.BigDecimal;

public record TypeTotal(RecordType recordType, BigDecimal total, Long recordCount) {
}
