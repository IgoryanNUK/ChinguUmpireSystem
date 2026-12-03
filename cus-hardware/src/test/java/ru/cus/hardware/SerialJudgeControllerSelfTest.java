package ru.cus.hardware;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import static ru.cus.hardware.SerialJudgeController.*;
import static ru.cus.hardware.CusProtocol.*;

/** Exercises real discovery and reader logic with a fake serial transport, no hardware required. */
public final class SerialJudgeControllerSelfTest {
    private static final PortOption USB=new PortOption("COM4","Silicon Labs CP210x",0x10c4);
    private static final PortOption OTHER=new PortOption("COM1","Legacy serial port",-1);
    private static final PortOption NEW_USB=new PortOption("COM7","USB Serial Device",0x303a);
    public static void main(String[] args) throws Exception {
        check(candidates(List.of(OTHER)).isEmpty(),"legacy port not probed");
        check(candidates(List.of(USB,OTHER)).equals(List.of(USB)),"unique USB device");
        FakeBackend backend=new FakeBackend(); backend.ports=List.of(USB,NEW_USB);
        try(SerialJudgeController controller=new SerialJudgeController(null,backend)) {
            await(()->controller.state().link()==Link.SELECT_PORT,"ambiguous USB devices");
            check(backend.opens.get()==0,"must not guess between devices");
            backend.ports=List.of(USB,OTHER);
            await(()->controller.state().link()==Link.ONLINE,"automatic handshake");
            check(controller.state().portName().equals("COM4"),"correct port");
            FakeConnection connection=backend.current;
            check(controller.poll()==null,"unverified press not emitted");
            connection.feed("PRESS,1,RED,12\nPRESS,2,BLUE,13\n");
            Received a=next(controller),b=next(controller);
            check(a.press().judge()==1&&a.connectedAtReceipt(),"connected press");
            check(b.press().judge()==2&&!b.connectedAtReceipt(),"disconnected press is feedback only");
            backend.ports=List.of(OTHER); connection.open=false;
            await(()->controller.state().link()!=Link.ONLINE,"lost link");
            check(controller.state().judges().stream().allMatch(v->v==PortState.UNKNOWN),"no stale connected indicators");
            backend.ports=List.of(NEW_USB,OTHER);
            await(()->controller.state().link()==Link.ONLINE&&controller.state().portName().equals("COM7"),"reconnect to changed port");
        }
        FakeBackend manual=new FakeBackend(); manual.ports=List.of(USB,NEW_USB);
        try(SerialJudgeController controller=new SerialJudgeController("COM7",manual)) {
            await(()->controller.state().link()==Link.ONLINE,"manual selection");
            check(controller.state().portName().equals("COM7"),"explicit port");
        }
        System.out.println("Control unit discovery/feedback tests passed");
    }
    private static Received next(SerialJudgeController c)throws Exception {
        long end=System.nanoTime()+3_000_000_000L;
        while(System.nanoTime()<end){Received r=c.poll();if(r!=null)return r;Thread.sleep(10);}
        throw new AssertionError("missing press");
    }
    private static void await(BooleanSupplier predicate,String message)throws Exception {
        long end=System.nanoTime()+5_000_000_000L;
        while(System.nanoTime()<end){if(predicate.getAsBoolean())return;Thread.sleep(10);}
        throw new AssertionError(message);
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static final class FakeBackend implements Backend {
        volatile List<PortOption> ports=List.of(); volatile FakeConnection current; final AtomicInteger opens=new AtomicInteger();
        public List<PortOption> devices(){return ports;}
        public Connection open(String name){opens.incrementAndGet(); current=new FakeConnection(); return current;}
    }
    private static final class FakeConnection implements Connection {
        volatile boolean open=true; private boolean first=true;
        private final ConcurrentLinkedQueue<Byte> bytes=new ConcurrentLinkedQueue<>();
        void feed(String text){for(byte b:text.getBytes(StandardCharsets.US_ASCII))bytes.add(b);}
        public int write(byte[] data){
            if(!open)return -1;
            if(first){first=false;feed("PRESS,1,BLUE,1\nREADY,CUS,0.1\n");}
            feed("STATUS,1,CONNECTED,10\nSTATUS,2,DISCONNECTED,10\nSTATUS,3,DISCONNECTED,10\nSTATUS,4,DISCONNECTED,10\nSTATUS,5,DISABLED,10\n");return data.length;
        }
        public int available(){return open?bytes.size():-1;}
        public int read(byte[] data,int count){int n=0;while(n<count){Byte b=bytes.poll();if(b==null)break;data[n++]=b;}return n;}
        public boolean isOpen(){return open;}
        public void close(){open=false;}
    }
}
