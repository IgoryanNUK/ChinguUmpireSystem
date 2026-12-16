package ru.cus.server;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("cus")
public record ServerProperties(Database database, String adminPassword) {
    public record Database(String host, int port, String user, String password, String sslMode) {
        public Database {
            if (host == null || !host.matches("[A-Za-z0-9.:-]+") || port < 1 || port > 65535
                    || user == null || user.isBlank() || password == null || password.isBlank()) {
                throw new IllegalArgumentException("Set valid CUS_DB_HOST, CUS_DB_PORT, CUS_DB_USER and CUS_DB_PASSWORD");
            }
            if (!java.util.Set.of("disable", "prefer", "require", "verify-ca", "verify-full").contains(sslMode)) {
                throw new IllegalArgumentException("Invalid CUS_DB_SSL_MODE");
            }
        }
        String url(String database) {
            if (!database.matches("[a-z][a-z0-9_]{0,62}")) throw new IllegalArgumentException("Invalid database name");
            String address = host.contains(":") ? "[" + host + "]" : host;
            return "jdbc:postgresql://" + address + ":" + port + "/" + database + "?sslmode=" + sslMode + "&connectTimeout=5&tcpKeepAlive=true";
        }
    }
}
