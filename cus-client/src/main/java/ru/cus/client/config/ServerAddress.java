package ru.cus.client.config;

import java.net.URI;
import java.net.URISyntaxException;

/** An optional remote endpoint; no credentials or URL path. */
public record ServerAddress(String host, int port) {
    public static final int DEFAULT_PORT = 8080;

    public ServerAddress {
        host = host == null ? "" : host.strip();
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Порт должен быть от 1 до 65535.");
        if (!host.isEmpty()) {
            if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
            if (host.isEmpty() || host.indexOf('%') >= 0 || host.indexOf('/') >= 0 || host.indexOf('@') >= 0
                    || host.indexOf('?') >= 0 || host.indexOf('#') >= 0 || host.indexOf('[') >= 0 || host.indexOf(']') >= 0) {
                throw invalidHost();
            }
            try {
                URI uri = new URI("http", null, host, port, null, null, null);
                if (uri.getHost() == null) throw invalidHost();
            } catch (URISyntaxException ex) { throw invalidHost(); }
        }
    }

    public boolean configured() { return !host.isEmpty(); }

    public String display() {
        if (!configured()) return "Адрес не задан";
        return (host.contains(":") ? "[" + host + "]" : host) + ":" + port;
    }

    private static IllegalArgumentException invalidHost() {
        return new IllegalArgumentException("Укажите IP-адрес или имя компьютера без протокола и порта.");
    }
}
