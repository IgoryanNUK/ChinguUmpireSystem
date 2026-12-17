package ru.cus.server;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.regex.Pattern;

/** No tournament data or credentials in discovery packets. */
final class DiscoveryResponder implements AutoCloseable {
    static final int PORT = 45831;
    private static final Pattern REQUEST = Pattern.compile("CUS_DISCOVER_1 ([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})");
    private final DatagramSocket socket;
    private final InetAddress httpBind;
    private final int httpPort;
    DiscoveryResponder(InetAddress httpBind, int httpPort, int discoveryPort) throws IOException {
        this.httpBind = httpBind; this.httpPort = httpPort;
        socket = new DatagramSocket(discoveryPort);
        Thread.ofPlatform().daemon().name("cus-discovery").start(this::run);
    }
    int port() { return socket.getLocalPort(); }
    private void run() {
        byte[] bytes = new byte[256];
        while (!socket.isClosed()) {
            DatagramPacket packet = new DatagramPacket(bytes, bytes.length);
            try {
                socket.receive(packet);
                if (!(packet.getAddress() instanceof Inet4Address) || packet.getAddress().isMulticastAddress()) continue;
                if (httpBind.isLoopbackAddress() && !packet.getAddress().isLoopbackAddress()) continue;
                // For explicit interface binding only advertise to peers reachable on that IPv4 subnet.
                if (!httpBind.isAnyLocalAddress() && !httpBind.isLoopbackAddress() && !sameSubnet(packet.getAddress())) continue;
                String request = new String(bytes, 0, packet.getLength(), StandardCharsets.US_ASCII);
                var match = REQUEST.matcher(request);
                if (!match.matches()) continue;
                byte[] response = ("CUS_SERVER_1 " + match.group(1) + " " + httpPort).getBytes(StandardCharsets.US_ASCII);
                socket.send(new DatagramPacket(response, response.length, packet.getAddress(), packet.getPort()));
            } catch (IOException ex) { if (socket.isClosed()) return; }
        }
    }
    private boolean sameSubnet(InetAddress peer) throws SocketException {
        NetworkInterface nic = NetworkInterface.getByInetAddress(httpBind);
        if (nic == null || !(httpBind instanceof Inet4Address)) return false;
        for (InterfaceAddress a : nic.getInterfaceAddresses()) {
            if (!a.getAddress().equals(httpBind)) continue;
            int prefix = a.getNetworkPrefixLength();
            if (prefix < 0 || prefix > 32) continue;
            byte[] x = httpBind.getAddress(), y = peer.getAddress();
            boolean same = true;
            for (int bit=0; bit<prefix; bit++) if (((x[bit/8]^y[bit/8]) & (1 << (7-bit%8))) != 0) { same=false; break; }
            if (same) return true;
        }
        return false;
    }
    @Override public void close() { socket.close(); }
}
