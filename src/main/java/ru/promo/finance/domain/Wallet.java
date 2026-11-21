package ru.promo.finance.domain;

import java.util.List;

public record Wallet(List<Category> categories, List<Transaction> transactions) {
  public Wallet {
    categories = List.copyOf(categories);
    transactions = List.copyOf(transactions);
  }

  public static Wallet empty() {
    return new Wallet(List.of(), List.of());
  }
}
