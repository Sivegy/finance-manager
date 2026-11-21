package ru.promo.finance.application;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import ru.promo.finance.domain.*;

public final class FinanceService {
  private static final BigDecimal ZERO = new BigDecimal("0.00");
  private final WalletRepository repository;
  private final Map<String, Account> accounts = new LinkedHashMap<>();
  private String current;

  public FinanceService(WalletRepository repository) throws IOException {
    this.repository = Objects.requireNonNull(repository);
    reload();
  }

  private void reload() throws IOException {
    Map<String, Account> loaded = new LinkedHashMap<>();
    try {
      for (Account a : repository.load()) {
        if (a == null
            || a.login() == null
            || !a.login().matches("[A-Za-z0-9_.-]{3,32}")
            || a.salt() == null
            || a.passwordHash() == null
            || loaded.containsKey(a.login()))
          throw new IllegalArgumentException("Некорректная учётная запись");
        validateWallet(a.wallet());
        loaded.put(a.login(), a);
      }
    } catch (RuntimeException e) {
      throw new IOException("Повреждён файл данных: " + e.getMessage(), e);
    }
    accounts.clear();
    accounts.putAll(loaded);
  }

  public void save() throws IOException {
    repository.save(List.copyOf(accounts.values()));
  }

  public String currentLogin() {
    return current;
  }

  public void register(String login, String password) {
    if (current != null) throw new IllegalArgumentException("Сначала выйдите из текущего аккаунта");
    if (login == null || !login.matches("[A-Za-z0-9_.-]{3,32}"))
      throw new IllegalArgumentException("Логин: 3–32 латинские буквы, цифры или символы _ . -");
    if (password == null || password.length() < 8 || password.length() > 128)
      throw new IllegalArgumentException("Пароль: от 8 до 128 символов");
    if (accounts.containsKey(login)) throw new IllegalArgumentException("Логин уже занят");
    String salt = Passwords.salt();
    accounts.put(login, new Account(login, salt, Passwords.hash(password, salt), Wallet.empty()));
  }

  public void login(String login, String password) throws IOException {
    if (current != null) throw new IllegalArgumentException("Сначала выйдите из текущего аккаунта");
    save();
    reload();
    Account a = accounts.get(login);
    if (a == null || password == null || !Passwords.matches(password, a.salt(), a.passwordHash()))
      throw new IllegalArgumentException("Неверный логин или пароль");
    current = login;
  }

  public void logout() throws IOException {
    requireUser();
    save();
    current = null;
  }

  private Account requireUser() {
    if (current == null) throw new IllegalArgumentException("Сначала авторизуйтесь");
    return accounts.get(current);
  }

  public Wallet wallet() {
    return requireUser().wallet();
  }

  private void replace(Wallet wallet) {
    Account a = requireUser();
    accounts.put(a.login(), a.withWallet(wallet));
  }

  public static BigDecimal money(String input, boolean allowZero) {
    try {
      if (input == null || !input.matches("\\d{1,15}([.,]\\d{1,2})?"))
        throw new IllegalArgumentException();
      BigDecimal n = new BigDecimal(input.replace(',', '.')).setScale(2, RoundingMode.UNNECESSARY);
      if (n.signum() < 0 || (!allowZero && n.signum() == 0)) throw new IllegalArgumentException();
      return n;
    } catch (RuntimeException e) {
      throw new IllegalArgumentException(
          allowZero
              ? "Сумма: неотрицательное число, до 2 знаков после запятой"
              : "Сумма: положительное число, до 2 знаков после запятой");
    }
  }

  private static String name(String input) {
    if (input == null
        || input.isBlank()
        || input.length() > 80
        || input.contains(",")
        || input.chars().anyMatch(Character::isISOControl))
      throw new IllegalArgumentException(
          "Название: 1–80 символов, без запятой и управляющих символов");
    return input.strip();
  }

  private static Category find(Wallet w, Kind kind, String name) {
    return w.categories().stream()
        .filter(c -> c.kind() == kind && c.name().equalsIgnoreCase(name.strip()))
        .findFirst()
        .orElseThrow(
            () ->
                new IllegalArgumentException("Категория не найдена: " + name + " (" + kind + ")"));
  }

  public void addCategory(Kind kind, String input) {
    Objects.requireNonNull(kind);
    String n = name(input);
    Wallet w = wallet();
    if (w.categories().stream().anyMatch(c -> c.kind() == kind && c.name().equalsIgnoreCase(n)))
      throw new IllegalArgumentException("Категория уже существует");
    List<Category> cs = new ArrayList<>(w.categories());
    cs.add(new Category(UUID.randomUUID(), n, kind, null));
    replace(new Wallet(cs, w.transactions()));
  }

  public void renameCategory(Kind kind, String oldName, String newName) {
    Wallet w = wallet();
    Category old = find(w, kind, oldName);
    String n = name(newName);
    if (w.categories().stream()
        .anyMatch(
            c -> !c.id().equals(old.id()) && c.kind() == kind && c.name().equalsIgnoreCase(n)))
      throw new IllegalArgumentException("Категория уже существует");
    List<Category> cs =
        w.categories().stream()
            .map(c -> c.id().equals(old.id()) ? new Category(c.id(), n, c.kind(), c.budget()) : c)
            .toList();
    replace(new Wallet(cs, w.transactions()));
  }

  public void deleteCategory(Kind kind, String category) {
    Wallet w = wallet();
    Category c = find(w, kind, category);
    if (w.transactions().stream().anyMatch(t -> t.categoryId().equals(c.id())))
      throw new IllegalArgumentException("Нельзя удалить категорию с операциями");
    replace(
        new Wallet(
            w.categories().stream().filter(x -> !x.id().equals(c.id())).toList(),
            w.transactions()));
  }

  public void setBudget(String category, BigDecimal amount) {
    Wallet w = wallet();
    Category c = find(w, Kind.EXPENSE, category);
    if (amount != null) amount = checkedMoney(amount, true);
    BigDecimal b = amount;
    replace(
        new Wallet(
            w.categories().stream()
                .map(x -> x.id().equals(c.id()) ? new Category(x.id(), x.name(), x.kind(), b) : x)
                .toList(),
            w.transactions()));
  }

  private static BigDecimal checkedMoney(BigDecimal n, boolean zero) {
    if (n == null) throw new IllegalArgumentException("Сумма обязательна");
    return money(n.toPlainString(), zero);
  }

  public void addTransaction(
      Kind kind, String category, BigDecimal amount, LocalDate date, String description) {
    Wallet w = wallet();
    Category c = find(w, kind, category);
    BigDecimal value = checkedMoney(amount, false);
    if (date == null) throw new IllegalArgumentException("Укажите дату");
    if (description == null
        || description.length() > 200
        || description.chars().anyMatch(Character::isISOControl))
      throw new IllegalArgumentException(
          "Описание: максимум 200 символов без управляющих символов");
    List<Transaction> ts = new ArrayList<>(w.transactions());
    ts.add(new Transaction(UUID.randomUUID(), c.id(), kind, value, date, description, null));
    replace(new Wallet(w.categories(), ts));
  }

  private static Wallet transferSide(
      Wallet w, Kind kind, BigDecimal amount, LocalDate date, String description, UUID transferId) {
    List<Category> cs = new ArrayList<>(w.categories());
    Category c =
        cs.stream()
            .filter(x -> x.kind() == kind && x.name().equalsIgnoreCase("Переводы"))
            .findFirst()
            .orElse(null);
    if (c == null) {
      c = new Category(UUID.randomUUID(), "Переводы", kind, null);
      cs.add(c);
    }
    List<Transaction> ts = new ArrayList<>(w.transactions());
    ts.add(new Transaction(UUID.randomUUID(), c.id(), kind, amount, date, description, transferId));
    return new Wallet(cs, ts);
  }

  public void transfer(String recipient, BigDecimal amount, LocalDate date) {
    Account sender = requireUser();
    Account target = accounts.get(recipient);
    if (target == null) throw new IllegalArgumentException("Получатель не найден");
    if (sender.login().equals(recipient))
      throw new IllegalArgumentException("Нельзя перевести деньги себе");
    BigDecimal value = checkedMoney(amount, false);
    if (date == null) throw new IllegalArgumentException("Укажите дату");
    UUID id = UUID.randomUUID();
    Wallet from =
        transferSide(
            sender.wallet(), Kind.EXPENSE, value, date, "Перевод пользователю " + recipient, id);
    Wallet to =
        transferSide(
            target.wallet(),
            Kind.INCOME,
            value,
            date,
            "Перевод от пользователя " + sender.login(),
            id);
    accounts.put(sender.login(), sender.withWallet(from));
    accounts.put(recipient, target.withWallet(to));
  }

  public Report report(LocalDate from, LocalDate to, List<String> names) {
    Wallet w = wallet();
    if (from != null && to != null && from.isAfter(to))
      throw new IllegalArgumentException("Начало периода позже конца");
    Set<String> selected = new HashSet<>();
    if (names != null)
      for (String n : names) {
        String clean = name(n).toLowerCase(Locale.ROOT);
        if (w.categories().stream().noneMatch(c -> c.name().equalsIgnoreCase(n.strip())))
          throw new IllegalArgumentException("Категория не найдена: " + n);
        selected.add(clean);
      }
    BigDecimal income = ZERO, expense = ZERO;
    List<Report.Row> rows = new ArrayList<>();
    for (Category c : w.categories()) {
      if (!selected.isEmpty() && !selected.contains(c.name().toLowerCase(Locale.ROOT))) continue;
      BigDecimal total = ZERO, allTime = ZERO;
      for (Transaction t : w.transactions())
        if (t.categoryId().equals(c.id())) {
          allTime = allTime.add(t.amount());
          if ((from == null || !t.date().isBefore(from)) && (to == null || !t.date().isAfter(to)))
            total = total.add(t.amount());
        }
      if (c.kind() == Kind.INCOME) income = income.add(total);
      else expense = expense.add(total);
      BigDecimal remaining = c.budget() == null ? null : c.budget().subtract(allTime);
      rows.add(new Report.Row(c.name(), c.kind(), total, c.budget(), remaining));
    }
    BigDecimal balance =
        w.transactions().stream()
            .map(t -> t.kind() == Kind.INCOME ? t.amount() : t.amount().negate())
            .reduce(ZERO, BigDecimal::add);
    return new Report(income, expense, balance, List.copyOf(rows));
  }

  public List<String> alerts() {
    Report r = report(null, null, List.of());
    List<String> messages = new ArrayList<>();
    for (Report.Row row : r.rows())
      if (row.budget() != null) {
        if (row.remaining().signum() < 0)
          messages.add("Бюджет «" + row.name() + "» превышен на " + row.remaining().negate());
        else if (row.budget().signum() > 0
            && row.total()
                    .multiply(BigDecimal.valueOf(100))
                    .compareTo(row.budget().multiply(BigDecimal.valueOf(80)))
                >= 0)
          messages.add(
              "Бюджет «"
                  + row.name()
                  + "» использован на 80% или более; остаток "
                  + row.remaining());
      }
    if (r.balance().signum() < 0) messages.add("Расходы превышают доходы; баланс " + r.balance());
    else if (r.balance().signum() == 0) messages.add("Баланс кошелька равен нулю");
    return List.copyOf(messages);
  }

  public void importWallet(Wallet w) {
    validateWallet(w);
    replace(w);
  }

  public static void validateWallet(Wallet w) {
    if (w == null || w.categories() == null || w.transactions() == null)
      throw new IllegalArgumentException("Кошелёк отсутствует");
    Map<UUID, Category> ids = new LinkedHashMap<>();
    Set<String> keys = new HashSet<>();
    for (Category c : w.categories()) {
      if (c == null || c.id() == null || c.kind() == null)
        throw new IllegalArgumentException("Некорректная категория");
      String n = name(c.name());
      if (!n.equals(c.name())
          || ids.putIfAbsent(c.id(), c) != null
          || !keys.add(c.kind() + ":" + n.toLowerCase(Locale.ROOT)))
        throw new IllegalArgumentException("Повтор категории или ID");
      if (c.budget() != null) {
        if (c.kind() != Kind.EXPENSE)
          throw new IllegalArgumentException("Бюджет только для расходов");
        checkedMoney(c.budget(), true);
      }
    }
    Set<UUID> transactionIds = new HashSet<>();
    for (Transaction t : w.transactions()) {
      if (t == null
          || t.id() == null
          || !transactionIds.add(t.id())
          || t.categoryId() == null
          || t.kind() == null
          || t.date() == null
          || t.description() == null
          || t.description().length() > 200
          || t.description().chars().anyMatch(Character::isISOControl))
        throw new IllegalArgumentException("Некорректная операция");
      Category c = ids.get(t.categoryId());
      if (c == null || c.kind() != t.kind())
        throw new IllegalArgumentException("Операция ссылается на неизвестную категорию");
      checkedMoney(t.amount(), false);
    }
  }
}
