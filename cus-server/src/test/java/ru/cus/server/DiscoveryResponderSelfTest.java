package ru.cus.server;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class DiscoveryResponderSelfTest {
    public static void main(String[] args) throws Exception {
        InetAddress local = InetAddress.getByName("127.0.0.1");
        try (DiscoveryResponder responder = new DiscoveryResponder(local, 8080, 0); DatagramSocket client = new DatagramSocket()) {
            client.setSoTimeout(250);
            send(client, local, responder.port(), "invalid request");
            try { client.receive(new DatagramPacket(new byte[256],256)); throw new AssertionError("Invalid query answered"); }
            catch (SocketTimeoutException expected) { }
            String nonce=UUID.randomUUID().toString();
            client.setSoTimeout(2000); send(client, local, responder.port(),"CUS_DISCOVER_1 "+nonce);
            DatagramPacket reply=new DatagramPacket(new byte[256],256); client.receive(reply);
            String actual=new String(reply.getData(),0,reply.getLength(),StandardCharsets.US_ASCII);
            if (!actual.equals("CUS_SERVER_1 "+nonce+" 8080")) throw new AssertionError(actual);
        }
        System.out.println("DiscoveryResponderSelfTest passed");
    }
    private static void send(DatagramSocket socket,InetAddress address,int port,String request) throws Exception {
        byte[] bytes=request.getBytes(StandardCharsets.US_ASCII); socket.send(new DatagramPacket(bytes,bytes.length,address,port));
    }
}
