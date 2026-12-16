package ru.cus.server;

import jakarta.annotation.PostConstruct;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.*;
import java.util.List;

@Service
final class AdminAuth {
    private final DatabaseManager db;
    private final ServerProperties properties;
    private String passwordHash;
    private byte[] accessCodeKey;
    private byte[] currentTokenHash;
    private Instant expiresAt = Instant.EPOCH;
    private Instant blockedUntil = Instant.EPOCH;
    private int failures;
    AdminAuth(DatabaseManager db, ServerProperties properties) { this.db = db; this.properties = properties; }
    record Session(String token, String role, Instant expiresAt) {}
    @PostConstruct void initialize() {
        db.system().update("INSERT INTO system_settings(key,value) VALUES ('access_code_key',to_jsonb(?::text)) ON CONFLICT (key) DO NOTHING", Passwords.token());
        String key = db.system().queryForList("SELECT value #>> '{}' FROM system_settings WHERE key='access_code_key'", String.class).getFirst();
        accessCodeKey = key.getBytes(StandardCharsets.UTF_8);
        List<String> stored = db.system().queryForList("SELECT value #>> '{}' FROM system_settings WHERE key='admin_password_hash'", String.class);
        if (!stored.isEmpty()) { passwordHash = stored.getFirst(); return; }
        String password = properties.adminPassword();
        if (password == null || password.length() < 12 || password.length() > 1024 || password.isBlank())
            throw new IllegalStateException("First startup: set CUS_ADMIN_PASSWORD (12–1024 characters)");
        passwordHash = Passwords.hash(password);
        db.system().update("INSERT INTO system_settings(key,value) VALUES ('admin_password_hash',to_jsonb(?::text))", passwordHash);
    }
    byte[] codeHash(String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(accessCodeKey, "HmacSHA256"));
            return mac.doFinal(code.getBytes(StandardCharsets.US_ASCII));
        } catch (java.security.GeneralSecurityException e) { throw new IllegalStateException("Access code hashing unavailable", e); }
    }
    synchronized Session login(String password) {
        db.ensureLock();
        Instant now = Instant.now();
        if (now.isBefore(blockedUntil)) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many login attempts");
        if (!Passwords.verify(password, passwordHash)) {
            if (++failures >= 5) { blockedUntil = now.plusSeconds(60); failures = 0; }
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
        failures = 0;
        String token = Passwords.token(); currentTokenHash = Passwords.tokenHash(token);
        expiresAt = Instant.now().plus(Duration.ofHours(12));
        // New successful login replaces the previous secretary session.
        return new Session(token, "SECRETARY", expiresAt);
    }
    synchronized boolean isSecretary(String authorization) {
        db.ensureLock();
        return authorization != null && authorization.startsWith("Bearer ") && authorization.length() <= 128 &&
            currentTokenHash != null && Instant.now().isBefore(expiresAt) &&
            MessageDigest.isEqual(currentTokenHash, Passwords.tokenHash(authorization.substring(7)));
    }
    synchronized Instant sessionExpiry(String authorization) { require(authorization); return expiresAt; }
    synchronized void require(String authorization) {
        if (!isSecretary(authorization)) throw new ApiException(HttpStatus.UNAUTHORIZED,"Authentication required");
    }
    synchronized void logout(String authorization) { require(authorization); currentTokenHash = null; expiresAt = Instant.EPOCH; }
}
