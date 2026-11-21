package ru.promo.finance;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import ru.promo.finance.application.FinanceService;
import ru.promo.finance.cli.ConsoleApp;
import ru.promo.finance.infrastructure.JsonStorage;

public final class Main {
  private Main() {}

  public static void main(String[] args) {
    if (args.length > 1) {
      System.err.println("Использование: java -jar finance-manager.jar [путь-к-файлу-данных.json]");
      System.exit(2);
    }
    Path path = Path.of(args.length == 0 ? "data/finance.json" : args[0]);
    try {
      FinanceService service = new FinanceService(new JsonStorage(path));
      java.nio.charset.Charset consoleCharset =
              java.nio.charset.Charset.forName(
                      System.getProperty("finance.console.charset", "UTF-8")
              );

      new ConsoleApp(
              service,
              new InputStreamReader(System.in, consoleCharset),
              new PrintWriter(System.out, true, consoleCharset),
              path
      ).run();
    } catch (IOException | RuntimeException e) {
      System.err.println("Критическая ошибка (данные могли не сохраниться): " + e.getMessage());
      System.exit(1);
    }
  }
}
