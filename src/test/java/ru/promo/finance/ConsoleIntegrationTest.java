package ru.promo.finance;

import static org.junit.jupiter.api.Assertions.*;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.promo.finance.application.FinanceService;
import ru.promo.finance.cli.ConsoleApp;
import ru.promo.finance.infrastructure.JsonStorage;

class ConsoleIntegrationTest {
  @TempDir Path temp;

  String run(String commands) throws Exception {
    Path store = temp.resolve("data.json");
    StringWriter output = new StringWriter();
    new ConsoleApp(
            new FinanceService(new JsonStorage(store)),
            new StringReader(commands),
            new PrintWriter(output, true),
            store)
        .run();
    return output.toString();
  }

  @Test
  void endToEndCliAndRestart() throws Exception {
    String snapshot = temp.resolve("wallet.json").toString(),
        csv = temp.resolve("report.csv").toString();
    String result =
        run(
            """
            help
            register alice password1
            register bob password2
            login alice password1
            category-add income Зарплата
            category-add expense "Коммунальные услуги"
            categories
            budget "Коммунальные услуги" 2500
            add income Зарплата 20000 2026-01-01 "Заработная плата"
            add expense "Коммунальные услуги" 3000 2026-01-02 Счёт
            transfer bob 200 2026-01-03
            history
            report 2026-01-01 2026-12-31 "Коммунальные услуги,Зарплата"
            """
                + "export-json \""
                + snapshot
                + "\"\n"
                + "export-csv \""
                + csv
                + "\" - - -\n"
                + """
                  category-rename expense "Коммунальные услуги" ЖКХ
                  budget ЖКХ off
                  import-json """
                + "\""
                + snapshot
                + "\"\n"
                + """
                  save
                  logout
                  login bob password2
                  report - - -
                  exit
                  """);
    assertTrue(result.contains("превышен на 500.00"), result);
    assertTrue(result.contains("Доходы за выбранный период: 200.00"), result);
    assertTrue(Files.readString(Path.of(csv)).contains("Коммунальные услуги"));
    assertTrue(Files.exists(Path.of(snapshot)));
    String restart = run("login alice password1\nreport - - -\nexit\n");
    assertTrue(restart.contains("Баланс всего кошелька: 16800.00"), restart);
  }

  @Test
  void invalidCommandsDoNotBreakLoop() throws Exception {
    String result =
        run(
            "nonsense\n"
                + "login alice wrong\n"
                + "register alice password1\n"
                + "login alice password1\n"
                + "category-add other x\n"
                + "category-add expense x\n"
                + "category-add expense \"unfinished\n"
                + "add expense x 0 2026-01-01 x\n"
                + "add expense x 2 bad x\n"
                + "report 2026-01-02 2026-01-01 -\n"
                + "category-delete expense x\n"
                + "exit\n");
    assertTrue(result.contains("Неизвестная команда"));
    assertTrue(result.contains("Незакрытые кавычки"));
    assertTrue(result.contains("Категория удалена"));
    assertTrue(result.contains("До свидания"));
  }

  @Test
  void registerShowsExpectedFormatWhenArgumentsAreMissingOrExtra() throws Exception {
    String result = run("register\nregister alice\nregister alice password1 extra\nexit\n");
    String message = "Ошибка: Формат сообщения должен быть: register [Login] [Password]";
    assertEquals(3, result.split(java.util.regex.Pattern.quote(message), -1).length - 1);
  }

  @Test
  void formatErrorsMatchHelpForEveryCommand() throws Exception {
    String[][] commands = {
      {"help extra", "help"},
      {"register", "register [Login] [Password]"},
      {"login", "login [Login] [Password]"},
      {"logout extra", "logout"},
      {"category-add", "category-add [income|expense] [Name]"},
      {"category-rename", "category-rename [income|expense] [OldName] [NewName]"},
      {"category-delete", "category-delete [income|expense] [Name]"},
      {"categories extra", "categories"},
      {"budget", "budget [Category] [Amount|off]"},
      {"add", "add [income|expense] [Category] [Amount] [Date] [Description]"},
      {"transfer", "transfer [Login] [Amount] [Date]"},
      {"history extra", "history"},
      {"report", "report [From|-] [To|-] [Categories|-]"},
      {"export-csv", "export-csv [File] [From|-] [To|-] [Categories|-]"},
      {"export-json", "export-json [File]"},
      {"import-json", "import-json [File]"},
      {"save extra", "save"},
      {"exit extra", "exit"}
    };
    StringBuilder input = new StringBuilder("help\n");
    for (String[] command : commands) input.append(command[0]).append('\n');
    input.append("exit\n");
    String output = run(input.toString());
    for (String[] command : commands) {
      assertTrue(output.contains("Ошибка: Формат сообщения должен быть: " + command[1]), output);
      assertTrue(output.contains("  " + command[1] + "  "), output);
    }
    assertTrue(output.contains("скобки вводить не нужно"));
    assertTrue(output.contains("Данные сохранены. До свидания!"));
  }

  @Test
  void eofSavesData() throws Exception {
    run("register alice password1\n");
    assertTrue(run("login alice password1\nexit\n").contains("Вход выполнен"));
  }

  @Test
  void cannotOverwriteMainDatabaseViaExport() throws Exception {
    String p = temp.resolve("data.json").toString();
    String r =
        run("register alice password1\nlogin alice password1\nexport-json \"" + p + "\"\nexit\n");
    assertTrue(r.contains("Нельзя использовать основной файл"));
    assertTrue(run("login alice password1\nexit\n").contains("Вход выполнен"));
  }
}
