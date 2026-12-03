package ru.cus.hardware;
import static ru.cus.hardware.CusProtocol.*;
public class CusProtocolSelfTest {
    public static void main(String[] args) {
        check(parse("READY,CUS,0.1").orElseThrow() instanceof Ready);
        check(parse("CONNECT,1,2340").orElseThrow().equals(new Status(1,PortState.CONNECTED,2340)));
        check(parse("DISCONNECT,1,8100").orElseThrow().equals(new Status(1,PortState.DISCONNECTED,8100)));
        check(parse("PRESS,1,RED,3815\r").orElseThrow().equals(new Press(1,Side.RED,3815)));
        check(parse("PRESS,1,BLUE,5103").orElseThrow().equals(new Press(1,Side.BLUE,5103)));
        check(parse("STATUS,5,DISABLED,0").orElseThrow().equals(new Status(5,PortState.DISABLED,0)));
        check(parse("STATUS,4,CONNECTED,100").isPresent());
        check(parse("STATUS,4,DISCONNECTED,100").isPresent());
        for(String bad:new String[]{"", "PRESS,0,RED,1", "PRESS,6,BLUE,1", "PRESS,1,WHITE,1", "PRESS,1,RED,-1", "PRESS,1,RED", "junk", "STATUS,1,BOGUS,1"})check(parse(bad).isEmpty());
        System.out.println("CUS protocol tests passed");
    }
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }
}
