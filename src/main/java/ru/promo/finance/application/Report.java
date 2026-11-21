package ru.promo.finance.application;

import java.math.BigDecimal;
import java.util.List;
import ru.promo.finance.domain.Kind;

public record Report(BigDecimal income, BigDecimal expense, BigDecimal balance, List<Row> rows) {
  public record Row(
      String name, Kind kind, BigDecimal total, BigDecimal budget, BigDecimal remaining) {}
}
