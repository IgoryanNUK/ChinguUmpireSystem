package ru.cus.client.server;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Private, per-Windows-user PostgreSQL cluster. Never installs a system service or touches another cluster. */
final class BundledPostgres {
    static final int PORT = 55432;
    static final String USER = "cus";
    private static final String MAJOR = "17";
    private final Path home, root, data, secret, log;

    BundledPostgres(Path home, Path root) {
        this.home = home.toAbsolutePath().normalize();
        this.root = root.toAbsolutePath().normalize();
        data = this.root.resolve("data");
        secret = this.root.resolve("credentials.dat");
        log = this.root.resolve("postgresql.log");
    }

    static BundledPostgres installed() {
        String path = System.getProperty("cus.postgres.home", "");
        String local = System.getenv("LOCALAPPDATA");
        if (!Platform.isWindows() || path.isBlank() || local == null || local.isBlank()) return null;
        return new BundledPostgres(Path.of(path), Path.of(local, "Chingu Umpire System", "postgresql-17"));
    }

    boolean initialized() { return Files.isRegularFile(data.resolve("PG_VERSION")); }
    Path log() { return log; }

    /** Called under LocalServerManager's process lock, never on the JavaFX thread. */
    String ensureStarted() throws IOException, InterruptedException {
        checkBinaries();
        Files.createDirectories(root);
        if (initialized() && !Files.isRegularFile(secret))
            throw new IOException("Не найден защищённый пароль встроенной БД. Данные не изменены.");
        String password = password();
        if (!initialized()) initialize(password);
        checkVersion();
        int status = status();
        if (status == 0) return password;
        if (status != 3) throw failure("Не удалось проверить встроенный PostgreSQL");
        // A fixed private port; never attach to an arbitrary PostgreSQL process on that port.
        int code = run("pg_ctl.exe", 65, "start", "-D", data.toString(), "-l", log.toString(),
                "-o", "-h 127.0.0.1 -p " + PORT, "-w", "-t", "45");
        if (code != 0 || status() != 0)
            throw failure("Не удалось запустить встроенный PostgreSQL (порт " + PORT + ")");
        return password;
    }

    boolean running() throws IOException, InterruptedException {
        if (!initialized()) return false;
        checkBinaries();
        checkVersion();
        int code = status();
        if (code != 0 && code != 3) throw failure("Не удалось проверить встроенный PostgreSQL");
        return code == 0;
    }

    void stop() throws IOException, InterruptedException {
        if (!running()) return;
        if (run("pg_ctl.exe", 60, "stop", "-D", data.toString(), "-m", "fast", "-w", "-t", "45") != 0
                || running()) throw failure("Не удалось штатно остановить встроенный PostgreSQL");
    }

    private void checkVersion() throws IOException {
        if (!MAJOR.equals(Files.readString(data.resolve("PG_VERSION")).strip()))
            throw new IOException("Версия существующей БД не совпадает с PostgreSQL " + MAJOR + ". Данные не изменены.");
    }

    private void initialize(String password) throws IOException, InterruptedException {
        // Never overwrite an unknown or partially initialized directory. Stage first; move only after success.
        if (Files.exists(data)) throw new IOException("Каталог встроенной БД существует, но не распознан. Данные не изменены: " + data);
        Path staging = Files.createTempDirectory(root, "init-");
        Path pwfile = Files.createTempFile(root, "pw-", ".tmp");
        try {
            Files.writeString(pwfile, password + "\n", StandardCharsets.US_ASCII, StandardOpenOption.TRUNCATE_EXISTING);
            if (run("initdb.exe", 150, "-D", staging.toString(), "--username=" + USER,
                    "--pwfile=" + pwfile, "--auth=scram-sha-256", "--encoding=UTF8", "--locale=C") != 0)
                throw failure("Не удалось создать встроенную БД");
            if (!Files.isRegularFile(staging.resolve("PG_VERSION"))) throw failure("PostgreSQL не создал каталог БД");
            Files.move(staging, data);
        } finally {
            // The one plaintext file is only used by initdb, never retained as configuration.
            Files.deleteIfExists(pwfile);
        }
    }

    private String password() throws IOException {
        byte[] plain = null;
        try {
            if (Files.exists(secret)) {
                if (Files.size(secret) > 16384) throw new IOException("Повреждён файл учётных данных встроенной БД.");
                plain = Crypt32Util.cryptUnprotectData(Files.readAllBytes(secret), WinCrypt.CRYPTPROTECT_UI_FORBIDDEN);
            } else {
                byte[] random = new byte[32];
                new SecureRandom().nextBytes(random);
                plain = HexFormat.of().formatHex(random).getBytes(StandardCharsets.US_ASCII);
                Arrays.fill(random, (byte) 0);
                byte[] protectedValue = Crypt32Util.cryptProtectData(plain, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN);
                Path temp = Files.createTempFile(root, "credentials-", ".tmp");
                try {
                    Files.write(temp, protectedValue, StandardOpenOption.TRUNCATE_EXISTING);
                    Files.move(temp, secret); // no replace: never silently regenerate an existing password
                } finally { Files.deleteIfExists(temp); }
            }
            String result = new String(plain, StandardCharsets.US_ASCII);
            if (!result.matches("[0-9a-f]{64}")) throw new IOException("Повреждён файл учётных данных встроенной БД.");
            return result;
        } catch (RuntimeException | LinkageError ex) {
            throw new IOException("Не удалось защитить или прочитать пароль встроенной БД через Windows DPAPI.");
        } finally { if (plain != null) Arrays.fill(plain, (byte) 0); }
    }

    private int status() throws IOException, InterruptedException {
        return run("pg_ctl.exe", 15, "status", "-D", data.toString());
    }

    private void checkBinaries() throws IOException {
        for (String file : List.of("initdb.exe", "pg_ctl.exe", "postgres.exe"))
            if (!Files.isRegularFile(home.resolve("bin").resolve(file))) throw failure("В установке отсутствует " + file);
    }

    private int run(String executable, int seconds, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        Path bin = home.resolve("bin");
        command.add(bin.resolve(executable).toString());
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command).directory(root.toFile())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
        // The bundled Java runtime also includes the Microsoft VC runtime DLLs used by its executables.
        String path = builder.environment().getOrDefault("PATH", "");
        builder.environment().put("PATH", bin + ";" + Path.of(System.getProperty("java.home"), "bin") + ";" + path);
        // No unrelated PG environment configuration may redirect or modify the private cluster.
        builder.environment().keySet().removeIf(k -> k.toUpperCase(java.util.Locale.ROOT).startsWith("PG"));
        try {
            Process p = builder.start();
            if (!p.waitFor(seconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw failure("Истекло время выполнения " + executable);
            }
            return p.exitValue();
        } catch (IOException ex) {
            throw failure("Ошибка запуска " + executable + ": " + ex.getMessage());
        }
    }

    private IOException failure(String message) { return new IOException(message + ". Журнал: " + log); }
}
