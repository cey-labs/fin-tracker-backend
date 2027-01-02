package com.ceylabs.fintrackerbackend.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DailyTotal(LocalDate date, BigDecimal total) {
}
