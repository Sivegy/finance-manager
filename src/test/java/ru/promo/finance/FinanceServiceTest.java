package ru.promo.finance;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.promo.finance.application.*;
import ru.promo.finance.domain.*;
import ru.promo.finance.infrastructure.JsonStorage;

class FinanceServiceTest {
  @TempDir Path temp;
  FinanceService s;
  JsonStorage storage;
  final LocalDate date = LocalDate.of(2026, 1, 15);

  static BigDecimal m(String n) {
    return new BigDecimal(n);
  }

  @BeforeEach
  void setup() throws IOException {
    storage = new JsonStorage(temp.resolve("data.json"));
    s = new FinanceService(storage);
  }

  void user() throws IOException {
    s.register("alice", "password1");
    s.login("alice", "password1");
  }

  void cat(Kind kind, String name) {
    s.addCategory(kind, name);
  }

  void add(Kind kind, String category, String amount) {
    s.addTransaction(kind, category, m(amount), date, "тест");
  }

  @Test
  void registerLoginAndLogout() throws IOException {
    user();
    assertEquals("alice", s.currentLogin());
    s.logout();
    assertNull(s.currentLogin());
    s.login("alice", "password1");
    assertEquals("alice", s.currentLogin());
  }

  @Test
  void invalidCredentialsAndLogin() {
    assertThrows(IllegalArgumentException.class, () -> s.register("a", "password1"));
    assertThrows(IllegalArgumentException.class, () -> s.register("alice", "short"));
    s.register("alice", "password1");
    assertThrows(IllegalArgumentException.class, () -> s.register("alice", "password2"));
    assertThrows(IllegalArgumentException.class, () -> s.login("alice", "wrong"));
    assertThrows(IllegalArgumentException.class, () -> s.login("nobody", "wrong"));
  }

  @Test
  void passwordNotStoredInPlaintext() throws IOException {
    user();
    s.save();
    assertFalse(Files.readString(temp.resolve("data.json")).contains("password1"));
  }

  @Test
  void authenticationRequired() {
    assertThrows(IllegalArgumentException.class, s::wallet);
    assertThrows(IllegalArgumentException.class, () -> s.addCategory(Kind.EXPENSE, "Еда"));
  }

  @Test
  void categoryValidationAndDuplicate() throws IOException {
    user();
    assertThrows(IllegalArgumentException.class, () -> cat(Kind.EXPENSE, "   "));
    cat(Kind.EXPENSE, "Еда");
    assertThrows(IllegalArgumentException.class, () -> cat(Kind.EXPENSE, "еда"));
    cat(Kind.INCOME, "Еда");
    assertEquals(2, s.wallet().categories().size());
  }

  @Test
  void renamePreservesTransactions() throws IOException {
    user();
    cat(Kind.EXPENSE, "Еда");
    add(Kind.EXPENSE, "Еда", "300");
    s.renameCategory(Kind.EXPENSE, "Еда", "Продукты");
    assertEquals(m("300.00"), s.report(null, null, List.of("Продукты")).expense());
  }

  @Test
  void duplicateRenameRejected() throws IOException {
    user();
    cat(Kind.EXPENSE, "A");
    cat(Kind.EXPENSE, "B");
    assertThrows(IllegalArgumentException.class, () -> s.renameCategory(Kind.EXPENSE, "A", "B"));
  }

  @Test
  void deleteOnlyEmptyCategory() throws IOException {
    user();
    cat(Kind.EXPENSE, "Еда");
    cat(Kind.EXPENSE, "Такси");
    add(Kind.EXPENSE, "Еда", "1");
    assertThrows(IllegalArgumentException.class, () -> s.deleteCategory(Kind.EXPENSE, "Еда"));
    s.deleteCategory(Kind.EXPENSE, "Такси");
    assertEquals(1, s.wallet().categories().size());
  }

  @Test
  void amountValidation() {
    assertEquals(m("10.25"), FinanceService.money("10,25", false));
    for (String x : List.of("-1", "0", "1.234", "abc", "NaN", "1e3", ""))
      assertThrows(IllegalArgumentException.class, () -> FinanceService.money(x, false), x);
    assertEquals(m("0.00"), FinanceService.money("0", true));
  }

  @Test
  void addingTransactionRequiresExistingCorrectCategory() throws IOException {
    user();
    cat(Kind.INCOME, "Зарплата");
    assertThrows(IllegalArgumentException.class, () -> add(Kind.EXPENSE, "Зарплата", "10"));
    assertThrows(
        IllegalArgumentException.class,
        () -> s.addTransaction(Kind.INCOME, "Зарплата", m("0"), date, ""));
  }

  @Test
  void totalsMatchAssignment() throws IOException {
    user();
    for (String c : List.of("Еда", "Развлечения", "Коммунальные услуги", "Такси"))
      cat(Kind.EXPENSE, c);
    cat(Kind.INCOME, "Зарплата");
    cat(Kind.INCOME, "Бонус");
    add(Kind.EXPENSE, "Еда", "300");
    add(Kind.EXPENSE, "Еда", "500");
    add(Kind.EXPENSE, "Развлечения", "3000");
    add(Kind.EXPENSE, "Коммунальные услуги", "3000");
    add(Kind.EXPENSE, "Такси", "1500");
    add(Kind.INCOME, "Зарплата", "20000");
    add(Kind.INCOME, "Зарплата", "40000");
    add(Kind.INCOME, "Бонус", "3000");
    s.setBudget("Еда", m("4000"));
    s.setBudget("Развлечения", m("3000"));
    s.setBudget("Коммунальные услуги", m("2500"));
    Report r = s.report(null, null, List.of());
    assertEquals(m("63000.00"), r.income());
    assertEquals(m("8300.00"), r.expense());
    assertEquals(m("54700.00"), r.balance());
    assertEquals(
        m("-500.00"),
        r.rows().stream()
            .filter(x -> x.name().equals("Коммунальные услуги"))
            .findFirst()
            .orElseThrow()
            .remaining());
    assertEquals(m("3200.00"), r.rows().get(0).remaining());
  }

  @Test
  void budgetChangeAndRemove() throws IOException {
    user();
    cat(Kind.EXPENSE, "Еда");
    s.setBudget("Еда", m("30"));
    add(Kind.EXPENSE, "Еда", "10");
    s.setBudget("Еда", m("20"));
    assertEquals(m("10.00"), s.report(null, null, List.of()).rows().get(0).remaining());
    s.setBudget("Еда", null);
    assertNull(s.report(null, null, List.of()).rows().get(0).budget());
  }

  @Test
  void filteredReportInclusiveAndBalanceGlobal() throws IOException {
    user();
    cat(Kind.EXPENSE, "Еда");
    cat(Kind.EXPENSE, "Такси");
    cat(Kind.INCOME, "Бонус");
    add(Kind.EXPENSE, "Еда", "10");
    add(Kind.EXPENSE, "Такси", "20");
    add(Kind.INCOME, "Бонус", "100");
    s.addTransaction(Kind.EXPENSE, "Еда", m("5"), date.minusDays(1), "");
    s.setBudget("Еда", m("50"));
    Report r = s.report(date, date, List.of("Еда", "Такси"));
    assertEquals(m("30.00"), r.expense());
    assertEquals(m("65.00"), r.balance());
    assertEquals(m("35.00"), r.rows().get(0).remaining());
    assertThrows(
        IllegalArgumentException.class, () -> s.report(date, date.minusDays(1), List.of()));
    assertThrows(IllegalArgumentException.class, () -> s.report(null, null, List.of("unknown")));
  }

  @Test
  void warningsThresholdExceededAndNegative() throws IOException {
    user();
    cat(Kind.EXPENSE, "Еда");
    s.setBudget("Еда", m("100"));
    add(Kind.EXPENSE, "Еда", "80");
    assertTrue(s.alerts().stream().anyMatch(x -> x.contains("80%")));
    assertTrue(s.alerts().stream().anyMatch(x -> x.contains("превышают")));
    add(Kind.EXPENSE, "Еда", "21");
    assertTrue(s.alerts().stream().anyMatch(x -> x.contains("превышен")));
  }

  @Test
  void zeroBudgetAndBalanceAlerts() throws IOException {
    user();
    assertTrue(s.alerts().stream().anyMatch(x -> x.contains("нулю")));
    cat(Kind.EXPENSE, "Еда");
    s.setBudget("Еда", m("0"));
    add(Kind.EXPENSE, "Еда", "1");
    assertTrue(s.alerts().stream().anyMatch(x -> x.contains("превышен")));
  }

  @Test
  void transferBothSidesPersistAfterRestart() throws IOException {
    s.register("alice", "password1");
    s.register("bob", "password2");
    s.login("alice", "password1");
    cat(Kind.INCOME, "Зарплата");
    add(Kind.INCOME, "Зарплата", "100");
    s.transfer("bob", m("25"), date);
    UUID transfer = s.wallet().transactions().get(1).transferId();
    assertEquals(m("75.00"), s.report(null, null, List.of()).balance());
    s.save();
    FinanceService restarted = new FinanceService(storage);
    restarted.login("bob", "password2");
    assertEquals(m("25.00"), restarted.report(null, null, List.of()).balance());
    assertEquals(transfer, restarted.wallet().transactions().get(0).transferId());
  }

  @Test
  void invalidTransfersAreAtomic() throws IOException {
    user();
    assertThrows(IllegalArgumentException.class, () -> s.transfer("alice", m("10"), date));
    assertThrows(IllegalArgumentException.class, () -> s.transfer("nobody", m("10"), date));
    assertEquals(0, s.wallet().transactions().size());
  }

  @Test
  void snapshotRoundTripAndInvalidSnapshotLeavesWalletIntact() throws IOException {
    user();
    cat(Kind.EXPENSE, "Еда");
    add(Kind.EXPENSE, "Еда", "3");
    Path file = temp.resolve("wallet.json");
    JsonStorage.exportWallet(file, s.wallet());
    var saved = JsonStorage.importWallet(file);
    s.addCategory(Kind.INCOME, "Бонус");
    s.importWallet(saved);
    assertEquals(1, s.wallet().categories().size());
    var bad =
        new Wallet(
            List.of(),
            List.of(
                new Transaction(
                    UUID.randomUUID(), UUID.randomUUID(), Kind.EXPENSE, m("1"), date, "", null)));
    assertThrows(IllegalArgumentException.class, () -> s.importWallet(bad));
    assertEquals(saved, s.wallet());
  }

  @Test
  void versionMismatchRejected() throws IOException {
    Files.writeString(temp.resolve("data.json"), "{\"version\":2,\"accounts\":[]}");
    assertThrows(IOException.class, () -> new FinanceService(storage));
  }

  @Test
  void corruptStorageNotOverwritten() throws IOException {
    Path p = temp.resolve("data.json");
    Files.writeString(p, "broken");
    assertThrows(IOException.class, () -> new FinanceService(storage));
    assertEquals("broken", Files.readString(p));
  }

  @Test
  void repeatedTransactionIdRejected() {
    UUID id = UUID.randomUUID(), cat = UUID.randomUUID();
    var t = new Transaction(id, cat, Kind.EXPENSE, m("1"), date, "", null);
    assertThrows(
        IllegalArgumentException.class,
        () ->
            FinanceService.validateWallet(
                new Wallet(List.of(new Category(cat, "Еда", Kind.EXPENSE, null)), List.of(t, t))));
  }
}
