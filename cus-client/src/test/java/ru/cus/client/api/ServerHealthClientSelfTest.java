package ru.cus.client.api;

import com.sun.net.httpserver.HttpServer;
import ru.cus.client.config.ServerAddress;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class ServerHealthClientSelfTest {
    public static void main(String[] args) throws Exception {
        ServerHealthClient client = new ServerHealthClient();
        AtomicInteger mode = new AtomicInteger();
        AtomicInteger redirectHits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/health", exchange -> {
            try {
                if (!exchange.getRequestMethod().equals("GET") || exchange.getRequestHeaders().containsKey("Authorization"))
                    throw new AssertionError("Unexpected health request");
                int current = mode.get();
                int status = current == 2 ? 503 : current == 3 ? 302 : 200;
                if (current == 3) exchange.getResponseHeaders().set("Location", "/redirect");
                String body = switch (current) {
                    case 1 -> "{\"status\":\"DOWN\"}";
                    case 4 -> "<html>UP</html>";
                    case 5 -> "x".repeat(5000);
                    default -> " { \"status\" : \"UP\" } \n";
                };
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                if (current == 6) {
                    try { Thread.sleep(6500); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                }
                exchange.getResponseBody().write(bytes);
            } finally { exchange.close(); }
        });
        server.createContext("/redirect", exchange -> { redirectHits.incrementAndGet(); exchange.sendResponseHeaders(204, -1); exchange.close(); });
        server.start();
        ServerAddress address = new ServerAddress("127.0.0.1", server.getAddress().getPort());
        try {
            check(client, new ServerAddress("", 8080), ServerHealthClient.State.NOT_CONFIGURED);
            check(client, address, ServerHealthClient.State.AVAILABLE);
            for (int i = 1; i <= 5; i++) {
                mode.set(i); check(client, address, ServerHealthClient.State.INVALID_RESPONSE);
            }
            if (redirectHits.get() != 0) throw new AssertionError("Redirect followed");
            mode.set(6); check(client, address, ServerHealthClient.State.UNREACHABLE);
        } finally { server.stop(0); }
        check(client, address, ServerHealthClient.State.UNREACHABLE);
        System.out.println("ServerHealthClientSelfTest passed");
    }

    private static void check(ServerHealthClient client, ServerAddress address, ServerHealthClient.State expected) throws Exception {
        var result = client.check(address).get(7, TimeUnit.SECONDS);
        if (result.state() != expected) throw new AssertionError("Expected " + expected + ", got " + result);
    }
}
