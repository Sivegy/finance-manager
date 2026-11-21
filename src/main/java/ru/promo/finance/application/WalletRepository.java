package ru.promo.finance.application;

import java.io.IOException;
import java.util.List;
import ru.promo.finance.domain.Account;

public interface WalletRepository {
  List<Account> load() throws IOException;

  void save(List<Account> accounts) throws IOException;
}
