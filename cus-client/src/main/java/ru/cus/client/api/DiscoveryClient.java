package ru.cus.client.api;

import ru.cus.client.config.ServerAddress;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** IPv4 discovery only. Replies are untrusted hints; caller must explicitly select an endpoint. */
public final class DiscoveryClient {
    public static final int PORT = 45831;
    private static final String REQUEST = "CUS_DISCOVER_1 ", REPLY = "CUS_SERVER_1 ";
    private final ServerHealthClient health;
    public DiscoveryClient(ServerHealthClient health) { this.health = health; }
    public CompletableFuture<List<ServerAddress>> search() {
        return CompletableFuture.supplyAsync(DiscoveryClient::receive).thenCompose(addresses -> {
            var checks = addresses.stream().map(a -> health.check(a).thenApply(r -> r.available() ? a : null)).toList();
            return CompletableFuture.allOf(checks.toArray(CompletableFuture[]::new)).thenApply(v ->
                    checks.stream().map(CompletableFuture::join).filter(Objects::nonNull).toList());
        });
    }
    private static List<ServerAddress> receive() {
        Set<ServerAddress> found = new LinkedHashSet<>();
        String nonce = UUID.randomUUID().toString();
        byte[] request = (REQUEST + nonce).getBytes(StandardCharsets.US_ASCII);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            Set<InetAddress> destinations = new LinkedHashSet<>();
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback()) continue;
                for (InterfaceAddress address : nic.getInterfaceAddresses())
                    if (address.getBroadcast() != null) destinations.add(address.getBroadcast());
            }
            // Limited broadcast fallback; some Wi-Fi access points block it.
            destinations.add(InetAddress.getByName("255.255.255.255"));
            for (InetAddress address : destinations) {
                try { socket.send(new DatagramPacket(request, request.length, address, PORT)); }
                catch (java.io.IOException ignored) { /* Another interface may still work. */ }
            }
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1800);
            byte[] data = new byte[256];
            while (found.size() < 12 && System.nanoTime() < deadline) {
                socket.setSoTimeout((int)Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime())));
                DatagramPacket packet = new DatagramPacket(data, data.length);
                try { socket.receive(packet); } catch (SocketTimeoutException ex) { break; }
                parseReply(new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.US_ASCII),
                        nonce, packet.getAddress()).ifPresent(found::add);
            }
        } catch (java.io.IOException | SecurityException ignored) { /* Manual connection remains available. */ }
        return List.copyOf(found);
    }
    static Optional<ServerAddress> parseReply(String reply, String nonce, InetAddress source) {
        String prefix = REPLY + nonce + " ";
        if (!reply.startsWith(prefix) || !(source instanceof Inet4Address) || source.isAnyLocalAddress() || source.isMulticastAddress()) return Optional.empty();
        String port = reply.substring(prefix.length());
        if (!port.matches("[0-9]{1,5}")) return Optional.empty();
        try { return Optional.of(new ServerAddress(source.getHostAddress(), Integer.parseInt(port))); }
        catch (IllegalArgumentException ex) { return Optional.empty(); }
    }
}
