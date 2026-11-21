package ru.promo.finance.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record Transaction(
    UUID id,
    UUID categoryId,
    Kind kind,
    BigDecimal amount,
    LocalDate date,
    String description,
    UUID transferId) {}
