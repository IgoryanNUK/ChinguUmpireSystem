package ru.cus.client.server;

import ru.cus.client.api.ServerHealthClient;
import ru.cus.client.config.ServerAddress;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Dev process manager. Never kills arbitrary Java processes; graceful stop requires our launch token. */
public final class LocalServerManager {
    private static final String JAR = "cus-server-0.1.0-SNAPSHOT.jar";
    private final Path directory = Path.of(System.getProperty("user.home"), ".chingu", "server");
    private final Path stateFile = directory.resolve("managed.properties"), log = directory.resolve("server.log");
    private final ServerHealthClient health;
    private final HttpClient http = HttpClient.newBuilder().proxy(ProxySelector.of(null)).followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(2)).build();
    public LocalServerManager(ServerHealthClient health) { this.health = health; }
    public record Config(int port, boolean lan, String dbHost, int dbPort, String dbUser, String dbPassword, String initialPassword, boolean bundled) {
        public Config(int port, boolean lan, String dbHost, int dbPort, String dbUser, String dbPassword, String initialPassword) {
            this(port, lan, dbHost, dbPort, dbUser, dbPassword, initialPassword, false);
        }
        public Config {
            if (port < 1 || port > 65535 || dbPort < 1 || dbPort > 65535) throw new IllegalArgumentException("Некорректный порт.");
            if (bundled && port == BundledPostgres.PORT) throw new IllegalArgumentException("Порт " + BundledPostgres.PORT + " занят встроенной БД. Выберите другой порт API.");
            if (!bundled && (dbHost == null || !dbHost.matches("[A-Za-z0-9.:-]+") || dbUser == null || dbUser.isBlank() || dbPassword == null || dbPassword.isBlank())) throw new IllegalArgumentException("Заполните параметры PostgreSQL.");
            if (initialPassword == null || (!initialPassword.isEmpty() && (initialPassword.isBlank() || initialPassword.length() < 12 || initialPassword.length() > 1024))) throw new IllegalArgumentException("Первичный пароль — от 12 до 1024 символов.");
        }
        @Override public String toString() { return "LocalServerConfig[port="+port+", lan="+lan+"]"; }
    }
    public record Status(boolean available, boolean managed, boolean processAlive, int port, String detail) {}
    public static final class StopUnconfirmed extends IOException {
        private final long pid; private final Instant started; private final int port;
        private StopUnconfirmed(Managed m,String message){super(message);pid=m.pid;started=m.started;port=m.port;}
    }
    private record Managed(long pid, Instant started, int port, String token, boolean bundled) {
        Optional<ProcessHandle> process() { return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).filter(p -> p.info().startInstant().map(started::equals).orElse(false)); }
    }
    public CompletableFuture<Status> status() { return CompletableFuture.supplyAsync(() -> {
        Managed managed = read(); int port = managed != null && managed.process().isPresent() ? managed.port : defaultPort();
        return statusAt(managed, port);
    }); }
    public CompletableFuture<Status> start(Config config) { return CompletableFuture.supplyAsync(() -> {
        try { return locked(() -> startLocked(config)); }
        catch (Exception ex) { throw new CompletionException(ex); }
    }); }
    public CompletableFuture<Status> stop() { return CompletableFuture.supplyAsync(() -> {
        try { return locked(this::stopLocked); }
        catch (Exception ex) { throw new CompletionException(ex); }
    }); }
    /** Force termination is a separate, explicitly authorized operation, tied to the failed stop's identity. */
    public CompletableFuture<Status> forceStop(StopUnconfirmed failure) {return CompletableFuture.supplyAsync(()->{
        try{return locked(()->{
            Managed m=read();
            if(m==null||m.pid!=failure.pid||!m.started.equals(failure.started)||m.port!=failure.port)
                throw new IOException("Процесс изменился. Обновите состояние сервера.");
            Optional<ProcessHandle> found=m.process();
            if(found.isPresent()){
                ProcessHandle process=found.get();
                if(!process.destroyForcibly()&&process.isAlive())throw new IOException("Windows не разрешила завершить процесс.");
                try{process.onExit().get(15,TimeUnit.SECONDS);}catch(TimeoutException e){throw new IOException("Процесс ещё не завершён. Обновите состояние.");}
            }
            Files.deleteIfExists(stateFile); stopBundled(m); return statusAt(null,m.port);
        });}catch(Exception e){throw new CompletionException(e);}
    });}
    public CompletableFuture<Status> restart(Config config) { return CompletableFuture.supplyAsync(() -> {
        try { return locked(() -> {
            var current=read();
            if(current!=null && current.bundled!=config.bundled)
                throw new IOException("Для смены базы данных сначала остановите сервер, затем запустите его заново.");
            stopLocked(); return startLocked(config);
        }); }
        catch (Exception ex) { throw new CompletionException(ex); }
    }); }
    public int defaultPort() {
        try { return new ServerAddress("127.0.0.1", Integer.parseInt(System.getenv().getOrDefault("CUS_PORT", "8080"))).port(); }
        catch (IllegalArgumentException ex) { return 8080; }
    }
    public Path logPath() { return log; }
    public boolean hasBundledDatabase() { return BundledPostgres.installed() != null; }
    public boolean bundledDatabaseInitialized() { var pg = BundledPostgres.installed(); return pg != null && pg.initialized(); }
    public Path bundledLogPath() { var pg = BundledPostgres.installed(); return pg == null ? null : pg.log(); }
    private void stopBundled(Managed m) throws IOException, InterruptedException {
        if (!m.bundled) return;
        var pg = BundledPostgres.installed();
        if (pg == null) throw new IOException("Не найдены компоненты встроенного PostgreSQL.");
        pg.stop();
    }
    /** Installation guard: no PID is terminated, only a private database is stopped when API is already down. */
    void prepareForMaintenance() throws Exception {
        locked(() -> {
            Managed m = read();
            if (m == null && Files.exists(stateFile)) throw new IOException("Не удалось проверить сохранённые данные процесса.");
            if (m != null && m.process().isPresent()) throw new IOException("Остановите сервер через приложение.");
            var pg = BundledPostgres.installed();
            if (pg != null) pg.stop();
            return null;
        });
    }
    public static List<String> lanAddresses(int port) {
        List<String> result = new ArrayList<>();
        try { for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!nic.isUp() || nic.isLoopback()) continue;
            for (InetAddress a : Collections.list(nic.getInetAddresses())) if (a instanceof Inet4Address && !a.isLinkLocalAddress()) result.add(a.getHostAddress()+":"+port);
        }} catch (SocketException ignored) {}
        return result.stream().distinct().sorted().toList();
    }
    private Status statusAt(Managed m, int port) {
        boolean alive = m != null && m.process().isPresent();
        var result = health.check(new ServerAddress("127.0.0.1", port)).join();
        return new Status(result.available(), alive, alive, port, result.detail());
    }
    private Status startLocked(Config c) throws Exception {
        Managed previous = read();
        if (previous != null && previous.process().isPresent()) throw new IOException("Управляемый сервер уже запущен или запускается.");
        if (health.check(new ServerAddress("127.0.0.1", c.port)).join().available()) throw new IOException("На этом порту уже отвечает сервер. Используйте существующий процесс.");
        Path jar = findJar();
        String token = HexFormat.of().formatHex(new SecureRandom().generateSeed(32));
        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        ProcessBuilder builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", executable).toString(), "-jar", jar.toString(), "--cus.local-control.enabled=true", "--server.shutdown=graceful", "--spring.lifecycle.timeout-per-shutdown-phase=20s");
        var env = builder.environment();
        BundledPostgres pg = c.bundled ? BundledPostgres.installed() : null;
        if (c.bundled && pg == null) throw new IOException("Встроенный PostgreSQL не установлен.");
        String dbPassword = pg != null ? pg.ensureStarted() : c.dbPassword;
        env.put("CUS_BIND_ADDRESS", c.lan ? "0.0.0.0" : "127.0.0.1");
        env.put("CUS_PORT", Integer.toString(c.port)); env.put("CUS_DB_HOST", pg != null ? "127.0.0.1" : c.dbHost); env.put("CUS_DB_PORT", Integer.toString(pg != null ? BundledPostgres.PORT : c.dbPort));
        env.put("CUS_DB_USER", pg != null ? BundledPostgres.USER : c.dbUser); env.put("CUS_DB_PASSWORD", dbPassword); env.put("CUS_ADMIN_PASSWORD", c.initialPassword);
        if (pg != null) env.put("CUS_DB_SSL_MODE", "disable");
        env.put("CUS_LOCAL_CONTROL_TOKEN", token);
        // Do not put credentials in the command line, preferences or logs. Inherited environment is a dev mechanism.
        builder.directory(directory.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
        Process p;
        try { p = builder.start(); } catch (IOException e) {
            if (pg != null) try { pg.stop(); } catch (Exception stop) { e.addSuppressed(stop); }
            throw e;
        }
        Instant started = p.info().startInstant().orElse(null);
        if (started == null) { p.destroy(); throw new IOException("Не удалось определить время запуска процесса."); }
        Managed managed = new Managed(p.pid(), started, c.port, token, c.bundled);
        try { write(managed); } catch (IOException ex) { p.destroy(); throw new IOException("Не удалось сохранить данные управления сервером.", ex); }
        long deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
        while (p.isAlive() && System.nanoTime() < deadline) {
            var status = statusAt(managed, c.port);
            if (status.available && p.isAlive()) return status;
            Thread.sleep(350);
        }
        if (!p.isAlive()) {
            Files.deleteIfExists(stateFile);
            stopBundled(managed);
            throw new IOException("Сервер завершился. Проверьте журнал и параметры PostgreSQL.");
        }
        return new Status(false, true, true, c.port, "Сервер ещё запускается. Обновите состояние или проверьте журнал.");
    }
    private Status stopLocked() throws Exception {
        Managed m = read();
        if (m == null || m.process().isEmpty()) throw new IOException("Этот процесс не был запущен через менеджер. Остановите его там, где он запущен.");
        ProcessHandle process = m.process().orElseThrow();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+m.port+"/api/v1/local-control/stop")).timeout(Duration.ofSeconds(8)).header("X-CUS-Local-Control", m.token).POST(HttpRequest.BodyPublishers.noBody()).build();
        HttpResponse<Void> response=null;
        try { response=http.send(request,HttpResponse.BodyHandlers.discarding()); }
        catch(IOException ex){ /* Shutdown may have begun even if the reply was lost. Verify process exit. */ }
        if(response!=null&&response.statusCode()!=202&&process.isAlive())
            throw new StopUnconfirmed(m,"Сервер отклонил запрос штатной остановки.");
        try { process.onExit().get(35, TimeUnit.SECONDS); }
        catch (TimeoutException ex) { throw new StopUnconfirmed(m,"Сервер не завершил работу после запроса остановки."); }
        Files.deleteIfExists(stateFile);
        stopBundled(m);
        return statusAt(null, m.port);
    }
    private Path findJar() throws IOException {
        String specified = System.getProperty("cus.server.jar", "");
        if (!specified.isBlank()) { Path p = Path.of(specified).toAbsolutePath(); if (Files.isRegularFile(p)) return p; throw new IOException("Не найден JAR, указанный в cus.server.jar."); }
        for (Path dir=Path.of(System.getProperty("user.dir")).toAbsolutePath(); dir!=null; dir=dir.getParent()) {
            Path p = dir.resolve("cus-server/target").resolve(JAR);
            if (Files.isRegularFile(p)) return p;
        }
        throw new IOException("Сначала соберите cus-server: Maven → Lifecycle → package.");
    }
    private Managed read() {
        try (InputStream in = Files.newInputStream(stateFile)) {
            Properties props = new Properties(); props.load(in);
            String token=props.getProperty("token"); if (token==null || !token.matches("[a-f0-9]{64}")) return null;
            int port = Integer.parseInt(props.getProperty("port")); new ServerAddress("127.0.0.1", port);
            return new Managed(Long.parseLong(props.getProperty("pid")), Instant.parse(props.getProperty("started")), port, token, Boolean.parseBoolean(props.getProperty("bundled", "false")));
        } catch (Exception ex) { return null; }
    }
    private void write(Managed m) throws IOException {
        Properties props = new Properties(); props.setProperty("pid", Long.toString(m.pid)); props.setProperty("started", m.started.toString()); props.setProperty("port", Integer.toString(m.port)); props.setProperty("token", m.token); props.setProperty("bundled", Boolean.toString(m.bundled));
        Path temp=Files.createTempFile(directory, "managed-", ".tmp");
        try { restrict(temp, false); try (OutputStream out=Files.newOutputStream(temp)) { props.store(out, "Local process management — do not share"); }
            try { Files.move(temp,stateFile,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException ex) { Files.move(temp,stateFile,StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temp); }
    }
    private static void restrict(Path p, boolean dir) throws IOException {
        if (Files.getFileStore(p).supportsFileAttributeView("posix")) Files.setPosixFilePermissions(p, PosixFilePermissions.fromString(dir ? "rwx------" : "rw-------"));
    }
    private <T> T locked(Callable<T> action) throws Exception {
        Files.createDirectories(directory); restrict(directory, true);
        try (FileChannel channel=FileChannel.open(directory.resolve("manager.lock"), StandardOpenOption.CREATE,StandardOpenOption.WRITE); var lock=channel.tryLock()) {
            if (lock==null) throw new IOException("Другая копия приложения управляет сервером.");
            return action.call();
        }
    }
}
