package ru.promo.finance.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import ru.promo.finance.application.FinanceService;
import ru.promo.finance.application.Report;
import ru.promo.finance.domain.Kind;
import ru.promo.finance.infrastructure.JsonStorage;

public final class ConsoleApp {
  private record CommandInfo(String format, String description, int argumentCount) {}

  private static final Map<String, CommandInfo> COMMANDS = createCommands();

  private static Map<String, CommandInfo> createCommands() {
    Map<String, CommandInfo> commands = new LinkedHashMap<>();
    commands.put("help", new CommandInfo("help", "показать справку", 0));
    commands.put(
        "register", new CommandInfo("register [Login] [Password]", "создать пользователя", 2));
    commands.put("login", new CommandInfo("login [Login] [Password]", "войти", 2));
    commands.put("logout", new CommandInfo("logout", "сохранить данные и выйти из аккаунта", 0));
    commands.put(
        "category-add",
        new CommandInfo("category-add [income|expense] [Name]", "создать категорию", 2));
    commands.put(
        "category-rename",
        new CommandInfo(
            "category-rename [income|expense] [OldName] [NewName]", "переименовать категорию", 3));
    commands.put(
        "category-delete",
        new CommandInfo(
            "category-delete [income|expense] [Name]", "удалить категорию без операций", 2));
    commands.put("categories", new CommandInfo("categories", "показать категории и бюджеты", 0));
    commands.put(
        "budget",
        new CommandInfo(
            "budget [Category] [Amount|off]", "установить бюджет или снять его командой off", 2));
    commands.put(
        "add",
        new CommandInfo(
            "add [income|expense] [Category] [Amount] [Date] [Description]",
            "добавить доход или расход",
            5));
    commands.put(
        "transfer",
        new CommandInfo("transfer [Login] [Amount] [Date]", "перевести другому пользователю", 3));
    commands.put("history", new CommandInfo("history", "показать все операции", 0));
    commands.put(
        "report", new CommandInfo("report [From|-] [To|-] [Categories|-]", "показать отчёт", 3));
    commands.put(
        "export-csv",
        new CommandInfo(
            "export-csv [File] [From|-] [To|-] [Categories|-]", "экспортировать отчёт в CSV", 4));
    commands.put(
        "export-json",
        new CommandInfo("export-json [File]", "сохранить снимок текущего кошелька", 1));
    commands.put(
        "import-json", new CommandInfo("import-json [File]", "заменить кошелёк снимком", 1));
    commands.put("save", new CommandInfo("save", "сохранить все данные", 0));
    commands.put("exit", new CommandInfo("exit", "сохранить и завершить работу", 0));
    return java.util.Collections.unmodifiableMap(commands);
  }

  private final FinanceService service;
  private final BufferedReader in;
  private final PrintWriter out;
  private final Path storePath;

  public ConsoleApp(FinanceService service, Reader input, PrintWriter output, Path storePath) {
    this.service = service;
    this.in = new BufferedReader(input);
    this.out = output;
    this.storePath = storePath.toAbsolutePath().normalize();
  }

  public void run() throws IOException {
    out.println("Личные финансы. Введите help для списка команд.");
    out.flush();
    boolean done = false;
    while (!done) {
      out.print(service.currentLogin() == null ? "> " : service.currentLogin() + "> ");
      out.flush();
      String line = in.readLine();
      if (line == null) break;
      try {
        List<String> args = tokenize(line);
        if (!args.isEmpty()) done = execute(args);
      } catch (IllegalArgumentException | IOException e) {
        out.println("Ошибка: " + e.getMessage());
      }
      out.flush();
    }
    service.save();
    out.println("Данные сохранены. До свидания!");
    out.flush();
  }

  static List<String> tokenize(String line) {
    List<String> tokens = new ArrayList<>();
    StringBuilder token = new StringBuilder();
    boolean quoted = false, started = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (c == '"') {
        quoted = !quoted;
        started = true;
      } else if (Character.isWhitespace(c) && !quoted) {
        if (started) {
          tokens.add(token.toString());
          token.setLength(0);
          started = false;
        }
      } else {
        token.append(c);
        started = true;
      }
    }
    if (quoted) throw new IllegalArgumentException("Незакрытые кавычки");
    if (started) tokens.add(token.toString());
    return tokens;
  }

  private static Kind kind(String value) {
    return switch (value.toLowerCase(Locale.ROOT)) {
      case "income" -> Kind.INCOME;
      case "expense" -> Kind.EXPENSE;
      default -> throw new IllegalArgumentException("Тип: income или expense");
    };
  }

  private static LocalDate date(String value) {
    if (value.equals("-")) return null;
    try {
      return LocalDate.parse(value);
    } catch (DateTimeParseException e) {
      throw new IllegalArgumentException("Дата: ГГГГ-ММ-ДД или -");
    }
  }

  private static LocalDate requiredDate(String value) {
    LocalDate d = date(value);
    if (d == null) throw new IllegalArgumentException("Укажите дату в формате ГГГГ-ММ-ДД");
    return d;
  }

  private static List<String> categories(String value) {
    return value.equals("-") ? List.of() : Arrays.asList(value.split(",", -1));
  }

  private Path safePath(String value) throws IOException {
    Path p = Path.of(value).toAbsolutePath().normalize();
    if (p.equals(storePath)
        || (Files.exists(p) && Files.exists(storePath) && Files.isSameFile(p, storePath)))
      throw new IllegalArgumentException(
          "Нельзя использовать основной файл данных для импорта или экспорта");
    return p;
  }

  private boolean execute(List<String> a) throws IOException {
    String cmd = a.get(0).toLowerCase(Locale.ROOT);
    CommandInfo command = COMMANDS.get(cmd);
    if (command == null) throw new IllegalArgumentException("Неизвестная команда. Введите help");
    if (a.size() != command.argumentCount() + 1) {
      throw new IllegalArgumentException("Формат сообщения должен быть: " + command.format());
    }
    switch (cmd) {
      case "help" -> {
        help();
      }
      case "register" -> {
        service.register(a.get(1), a.get(2));
        out.println("Аккаунт создан. Выполните login.");
      }
      case "login" -> {
        service.login(a.get(1), a.get(2));
        out.println("Вход выполнен.");
        showAlerts();
      }
      case "logout" -> {
        service.logout();
        out.println("Вы вышли из аккаунта; данные сохранены.");
      }
      case "category-add" -> {
        service.addCategory(kind(a.get(1)), a.get(2));
        out.println("Категория создана.");
      }
      case "category-rename" -> {
        service.renameCategory(kind(a.get(1)), a.get(2), a.get(3));
        out.println("Категория переименована.");
      }
      case "category-delete" -> {
        service.deleteCategory(kind(a.get(1)), a.get(2));
        out.println("Категория удалена.");
      }
      case "categories" -> {
        service
            .wallet()
            .categories()
            .forEach(
                c ->
                    out.printf(
                        "%s | %s | бюджет: %s%n",
                        c.kind(), c.name(), c.budget() == null ? "не задан" : c.budget()));
      }
      case "budget" -> {
        service.setBudget(
            a.get(1),
            a.get(2).equalsIgnoreCase("off") ? null : FinanceService.money(a.get(2), true));
        out.println("Бюджет обновлён.");
        showAlerts();
      }
      case "add" -> {
        service.addTransaction(
            kind(a.get(1)),
            a.get(2),
            FinanceService.money(a.get(3), false),
            requiredDate(a.get(4)),
            a.get(5));
        out.println("Операция добавлена.");
        showAlerts();
      }
      case "transfer" -> {
        service.transfer(a.get(1), FinanceService.money(a.get(2), false), requiredDate(a.get(3)));
        out.println("Перевод выполнен.");
        showAlerts();
      }
      case "report" -> {
        out.print(
            formatReport(service.report(date(a.get(1)), date(a.get(2)), categories(a.get(3)))));
      }
      case "history" -> {
        var w = service.wallet();
        w.transactions()
            .forEach(
                t -> {
                  String n =
                      w.categories().stream()
                          .filter(c -> c.id().equals(t.categoryId()))
                          .findFirst()
                          .orElseThrow()
                          .name();
                  out.printf(
                      "%s | %s | %s | %s | %s%s%n",
                      t.date(),
                      t.kind(),
                      n,
                      t.amount(),
                      t.description(),
                      t.transferId() == null ? "" : " | перевод " + t.transferId());
                });
      }
      case "export-json" -> {
        JsonStorage.exportWallet(safePath(a.get(1)), service.wallet());
        out.println("Снимок экспортирован.");
      }
      case "import-json" -> {
        service.importWallet(JsonStorage.importWallet(safePath(a.get(1))));
        out.println("Кошелёк заменён данными снимка.");
        showAlerts();
      }
      case "export-csv" -> {
        Report r = service.report(date(a.get(2)), date(a.get(3)), categories(a.get(4)));
        JsonStorage.write(safePath(a.get(1)), csv(r));
        out.println("Отчёт экспортирован.");
      }
      case "save" -> {
        service.save();
        out.println("Данные сохранены.");
      }
      case "exit" -> {
        return true;
      }
      default -> throw new IllegalArgumentException("Неизвестная команда. Введите help");
    }
    return false;
  }

  private void showAlerts() {
    for (String alert : service.alerts()) out.println("Внимание: " + alert);
  }

  public static String formatReport(Report r) {
    StringBuilder s = new StringBuilder();
    s.append("Доходы за выбранный период: ")
        .append(r.income())
        .append("\nРасходы за выбранный период: ")
        .append(r.expense())
        .append("\nБаланс всего кошелька: ")
        .append(r.balance())
        .append('\n');
    s.append("Категория | тип | сумма за период | бюджет за всё время | остаток за всё время\n");
    for (Report.Row row : r.rows())
      s.append(row.name())
          .append(" | ")
          .append(row.kind())
          .append(" | ")
          .append(row.total())
          .append(" | ")
          .append(row.budget() == null ? "—" : row.budget())
          .append(" | ")
          .append(row.remaining() == null ? "—" : row.remaining())
          .append('\n');
    return s.toString();
  }

  private static String csvCell(Object v) {
    return "\"" + (v == null ? "" : v.toString().replace("\"", "\"\"")) + "\"";
  }

  public static String csv(Report r) {
    StringBuilder s =
        new StringBuilder(
            "тип_строки,категория,тип,сумма_за_период,бюджет_за_все_время,остаток_за_все_время\r\n");
    s.append("итог,доходы,,")
        .append(csvCell(r.income()))
        .append(",,\r\nитог,расходы,,")
        .append(csvCell(r.expense()))
        .append(",,\r\nитог,баланс_всего_кошелька,,")
        .append(csvCell(r.balance()))
        .append(",,\r\n");
    for (Report.Row row : r.rows())
      s.append("категория,")
          .append(csvCell(row.name()))
          .append(',')
          .append(csvCell(row.kind()))
          .append(',')
          .append(csvCell(row.total()))
          .append(',')
          .append(csvCell(row.budget()))
          .append(',')
          .append(csvCell(row.remaining()))
          .append("\r\n");
    return s.toString();
  }
  private void help() {
    String commands = COMMANDS.values().stream()
            .map(command -> String.format(
                    "  %-64s %s",
                    command.format(),
                    command.description()
            ))
            .collect(java.util.stream.Collectors.joining("\n"));

    out.println("Команды:\n" + commands + "\n\n" + """
            Вместо параметров в квадратных скобках укажите значения; скобки вводить не нужно.
            Login — логин;
            Password — пароль;
            Name и Category — название категории;
            OldName и NewName — старое и новое название;
            Amount — сумма;
            Description — описание операции;
            File — путь к файлу;
            income — доход, expense — расход;
            вариант off снимает бюджет;
            Date — дата операции;
            From и To — границы периода в формате ГГГГ-ММ-ДД. Границы периода включаются;
            Categories — названия категорий через запятую;
            В фильтре используйте "-" вместо даты или списка категорий, чтобы не ограничивать выбор.
            Пример: "report - - Еда" - покажет только категорию "Еда" за все время;
                      "report 2026-01-01 2026-01-31 -" - все категории за январь 2026 года;
            Значения с пробелами заключайте в двойные кавычки.
            Пример: register alice password123
            Пример: report 2026-01-01 2026-12-31 "Еда,Такси"
            Пример: add expense "Коммунальные услуги" 1500.00 2026-11-18 "Оплата"
            """.stripTrailing());
  }
}
