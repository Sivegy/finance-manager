package ru.promo.finance.domain;

public record Account(String login, String salt, String passwordHash, Wallet wallet) {
  public Account withWallet(Wallet value) {
    return new Account(login, salt, passwordHash, value);
  }
}
