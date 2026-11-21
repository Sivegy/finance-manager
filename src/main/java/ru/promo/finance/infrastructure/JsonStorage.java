package ru.promo.finance.infrastructure;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import ru.promo.finance.application.WalletRepository;
import ru.promo.finance.domain.Account;
import ru.promo.finance.domain.Wallet;

public final class JsonStorage implements WalletRepository {
  private final Path file;
  private static final ObjectMapper MAPPER =
      new ObjectMapper()
          .registerModule(new JavaTimeModule())
          .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
          .enable(SerializationFeature.INDENT_OUTPUT)
          .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

  public record Store(int version, List<Account> accounts) {}

  public record WalletSnapshot(int version, Wallet wallet) {}

  public JsonStorage(Path file) {
    this.file = file;
  }

  @Override
  public List<Account> load() throws IOException {
    if (!Files.exists(file)) return List.of();
    Store store = MAPPER.readValue(file.toFile(), Store.class);
    if (store.version() != 1 || store.accounts() == null)
      throw new IOException("Неподдерживаемый или повреждённый файл данных");
    return store.accounts();
  }

  @Override
  public void save(List<Account> accounts) throws IOException {
    write(file, MAPPER.writeValueAsString(new Store(1, accounts)));
  }

  public static void exportWallet(Path path, Wallet wallet) throws IOException {
    write(path, MAPPER.writeValueAsString(new WalletSnapshot(1, wallet)));
  }

  public static Wallet importWallet(Path path) throws IOException {
    WalletSnapshot snapshot = MAPPER.readValue(path.toFile(), WalletSnapshot.class);
    if (snapshot.version() != 1 || snapshot.wallet() == null)
      throw new IOException("Неподдерживаемый или повреждённый снимок кошелька");
    return snapshot.wallet();
  }

  public static void write(Path path, String text) throws IOException {
    Path target = path.toAbsolutePath().normalize();
    Path parent = target.getParent();
    Files.createDirectories(parent);
    Path tmp = Files.createTempFile(parent, ".finance-", ".tmp");
    try {
      Files.writeString(tmp, text, StandardCharsets.UTF_8);
      try {
        Files.move(
            tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(tmp);
    }
  }
}
