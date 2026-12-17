package ru.cus.client.api;
import java.net.InetAddress;
import ru.cus.client.config.ServerAddress;
public final class DiscoveryClientSelfTest {
    public static void main(String[] args) throws Exception {
        var source=InetAddress.getByName("192.168.10.5");
        String nonce="unit-test-nonce", prefix="CUS_SERVER_1 "+nonce+" ";
        if(!DiscoveryClient.parseReply(prefix+"8080",nonce,source).orElseThrow().equals(new ServerAddress("192.168.10.5",8080))) throw new AssertionError();
        for(String text:new String[]{"CUS_SERVER_1 other 8080",prefix+"0",prefix+"65536",prefix+"8080 1.2.3.4",prefix+"http://host",prefix+"-1"}) {
            if(DiscoveryClient.parseReply(text,nonce,source).isPresent()) throw new AssertionError("Accepted invalid reply");
        }
        if(DiscoveryClient.parseReply(prefix+"8080",nonce,InetAddress.getByName("224.0.0.1")).isPresent()) throw new AssertionError();
        System.out.println("DiscoveryClientSelfTest passed");
    }
}
