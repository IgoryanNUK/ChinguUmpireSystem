package ru.cus.server;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.sql.*;

@Component
final class DatabaseManager {
    static final String SYSTEM = "chingu_system";
    private final ServerProperties.Database config;
    private Connection lockConnection;
    private HikariDataSource systemPool;
    DatabaseManager(ServerProperties props) { this.config = props.database(); }
    @PostConstruct void initialize() throws SQLException {
        try {
            lockConnection = DriverManager.getConnection(config.url("postgres"), config.user(), config.password());
            try (var s = lockConnection.createStatement(); var r = s.executeQuery("SELECT pg_try_advisory_lock(435553, 1)")) {
                if (!r.next() || !r.getBoolean(1)) throw new IllegalStateException("Another CUS server is already running on this PostgreSQL instance");
            }
            if (!exists(SYSTEM)) create(SYSTEM);
            systemPool = migratedPool(SYSTEM, "system");
        } catch (SQLException | RuntimeException e) { close(); throw e; }
    }
    synchronized void ensureLock() {
        try { if (lockConnection == null || !lockConnection.isValid(2)) throw new IllegalStateException("Server lost its PostgreSQL instance lock; restart required"); }
        catch (SQLException e) { throw new IllegalStateException("Cannot verify instance lock", e); }
    }
    JdbcTemplate system() { ensureLock(); return new JdbcTemplate(systemPool); }
    synchronized boolean exists(String name) throws SQLException {
        try (var s = lockConnection.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
            s.setString(1, name); try (var r = s.executeQuery()) { return r.next(); }
        }
    }
    synchronized void create(String name) throws SQLException {
        ensureLock();
        if (!name.equals(SYSTEM) && !name.matches("tournament_[0-9a-f]{32}")) throw new IllegalArgumentException("Invalid tournament database name");
        try (var s = lockConnection.createStatement()) { s.executeUpdate("CREATE DATABASE \"" + name + "\""); }
    }
    HikariDataSource migratedPool(String name, String migrations) {
        ensureLock();
        HikariConfig c = new HikariConfig();
        c.setJdbcUrl(config.url(name)); c.setUsername(config.user()); c.setPassword(config.password());
        c.setMaximumPoolSize(4); c.setMinimumIdle(0); c.setConnectionTimeout(5000); c.setPoolName("cus-" + name);
        HikariDataSource pool = new HikariDataSource(c);
        try { Flyway.configure().dataSource(pool).locations("classpath:db/" + migrations).cleanDisabled(true).load().migrate(); return pool; }
        catch (RuntimeException e) { pool.close(); throw e; }
    }
    @PreDestroy void close() {
        if (systemPool != null) systemPool.close();
        if (lockConnection != null) try { lockConnection.close(); } catch (SQLException ignored) {}
    }
}
