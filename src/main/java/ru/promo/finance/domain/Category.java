package ru.promo.finance.domain;

import java.math.BigDecimal;
import java.util.UUID;

public record Category(UUID id, String name, Kind kind, BigDecimal budget) {}
