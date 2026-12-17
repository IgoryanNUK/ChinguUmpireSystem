package ru.cus.client.config;

import java.util.Locale;

public enum InstallationMode {
    FULL, CLIENT;

    public boolean supportsLocalServer() { return this == FULL; }

    public static InstallationMode parse(String value) {
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "full" -> FULL;
            case "client" -> CLIENT;
            default -> throw new IllegalArgumentException("cus.installation must be full or client");
        };
    }
}
