package ru.cus.hardware;

import com.fazecast.jSerialComm.SerialPort;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import static ru.cus.hardware.CusProtocol.*;

/** A single background worker discovers, verifies and reconnects the control unit. */
public final class SerialJudgeController implements AutoCloseable {
    public enum Link { SEARCHING, SELECT_PORT, OPENING, WAITING, ONLINE, LOST, UNRECOGNIZED, CLOSED }
    public record State(Link link, List<PortState> judges, String portName, String detail) {}
    /** Every valid press from a verified unit can be displayed. Only fresh connected channels may score. */
    public record Received(Press press, long receivedNanos, boolean connectedAtReceipt) {}
    public record PortOption(String name, String description, int vendorId) {
        public PortOption { Objects.requireNonNull(name); description=Objects.requireNonNullElse(description, "").strip(); }
        public boolean usbCandidate() {
            String d=(name+" "+description).toLowerCase(Locale.ROOT);
            return vendorId>0 || d.matches(".*(usb|cp210|ch340|ch341|ch910|ftdi|ft232|pl2303|silicon labs|espressif|wch|ttyacm|ttyusb).*");
        }
        @Override public String toString() { return description.isBlank()?name:description+" · "+name; }
    }
    private static final long SECOND=1_000_000_000L;
    private static final byte[] STATUS="STATUS\n".getBytes(StandardCharsets.US_ASCII);
    private final String manualPort; // null = conservative automatic discovery
    private final Backend backend;
    private final ConcurrentLinkedQueue<Received> presses=new ConcurrentLinkedQueue<>();
    private final AtomicInteger pending=new AtomicInteger();
    private volatile boolean stopping;
    private volatile State state=new State(Link.SEARCHING,unknown(),"","");
    private final Thread worker;

    /** Fixed manually selected port. Reconnects to that port, never another one. */
    public SerialJudgeController(String portName) { this(Objects.requireNonNull(portName), NATIVE); }
    public static SerialJudgeController automatic() { return new SerialJudgeController(null,NATIVE); }
    // Injectable transport for deterministic tests without an actual USB device.
    SerialJudgeController(String manualPort, Backend backend) {
        this.manualPort=manualPort; this.backend=Objects.requireNonNull(backend);
        worker=new Thread(this::run,"cus-control-unit"); worker.setDaemon(true); worker.start();
    }
    public static List<PortOption> devices() { return NATIVE.devices(); }
    public static List<String> ports() { return devices().stream().map(PortOption::name).toList(); }
    /** Never guess between multiple USB serial devices. A single legacy/non-USB port requires manual selection. */
    static List<PortOption> candidates(List<PortOption> all) { return all.stream().filter(PortOption::usbCandidate).toList(); }
    private static List<PortState> unknown() { return java.util.Collections.nCopies(5,PortState.UNKNOWN); }
    public State state() { return state; }
    public Received poll() { Received r=presses.poll(); if(r!=null)pending.decrementAndGet(); return r; }
    public void discardPresses() { while(poll()!=null) {} }
    @Override public void close() { stopping=true; worker.interrupt(); }
    private void publish(Link link,String port,String detail) { state=new State(link,unknown(),port,detail); }

    private void run() {
        // If a device fails the protocol handshake, do not continually reset/probe it.
        PortOption rejected=null;
        try {
            while(!stopping) {
                try {
                    List<PortOption> all=backend.devices();
                    List<PortOption> eligible=manualPort==null?candidates(all):all.stream().filter(p->p.name().equals(manualPort)).toList();
                    if(eligible.size()!=1) {
                        rejected=null;
                        if(manualPort==null && (!all.isEmpty())) publish(Link.SELECT_PORT,"","Выберите устройство вручную");
                        else publish(Link.SEARCHING,Objects.requireNonNullElse(manualPort,""),"Ожидание устройства");
                    } else {
                        PortOption selected=eligible.getFirst();
                        if(selected.equals(rejected)) publish(Link.UNRECOGNIZED,selected.name(),"Устройство не отвечает по протоколу CUS");
                        else {
                            publish(Link.OPENING,selected.name(),"");
                            try(Connection port=backend.open(selected.name())) {
                                if(!session(port,selected.name())) rejected=selected;
                                else rejected=null;
                            } finally { discardPresses(); }
                        }
                    }
                } catch(InterruptedException ex) { throw ex; }
                catch(RuntimeException | LinkageError ex) {
                    if(!stopping) publish(Link.LOST,state.portName(),ex.getMessage()==null?ex.getClass().getSimpleName():ex.getMessage());
                }
                if(!stopping)Thread.sleep(1200);
            }
        } catch(InterruptedException ex) { Thread.currentThread().interrupt(); }
        finally { discardPresses(); publish(Link.CLOSED,"",""); }
    }
    /** False means the port never established the CUS protocol. True means normal shutdown. */
    private boolean session(Connection port,String name) throws InterruptedException {
        PortState[] states=new PortState[5]; Arrays.fill(states,PortState.UNKNOWN);
        long[] seen=new long[5];
        long opened=System.nanoTime(), nextQuery=opened;
        boolean verified=false, wasOnline=false;
        publish(Link.WAITING,name,"Ожидание ответа блока");
        byte[] buf=new byte[512]; StringBuilder line=new StringBuilder(); boolean overflow=false;
        while(!stopping) {
            long now=System.nanoTime();
            if(now-nextQuery>=0) {
                if(port.write(STATUS)!=STATUS.length)throw new IllegalStateException("Не удалось отправить запрос состояния");
                nextQuery=now+SECOND;
            }
            int available=port.available();
            if(available<0 || !port.isOpen())throw new IllegalStateException("Связь с блоком потеряна");
            if(available>0) {
                int n=port.read(buf,Math.min(available,buf.length));
                if(n<0)throw new IllegalStateException("Ошибка чтения данных");
                for(int i=0;i<n;i++) {
                    int c=buf[i]&255;
                    if(c=='\n') {
                        if(!overflow) {
                            String raw=line.toString().strip();
                            Event e=CusProtocol.parse(raw).orElse(null);
                            long received=System.nanoTime();
                            if(e instanceof Ready) {
                                verified=true; Arrays.fill(states,PortState.UNKNOWN); Arrays.fill(seen,0);
                                wasOnline=false; opened=received; discardPresses(); nextQuery=received;
                            } else if(e instanceof Status s) {
                                // READY or a correctly formed STATUS response is proof of the CUS protocol.
                                if(raw.startsWith("STATUS,"))verified=true;
                                states[s.judge()-1]=s.state(); seen[s.judge()-1]=received;
                            } else if(e instanceof Press p && verified) {
                                int j=p.judge()-1;
                                boolean connected=states[j]==PortState.CONNECTED && seen[j]!=0 && received-seen[j]<3*SECOND;
                                if(pending.incrementAndGet()>4096) { pending.decrementAndGet(); throw new IllegalStateException("Переполнение очереди сигналов"); }
                                presses.add(new Received(p,received,connected));
                            }
                        }
                        line.setLength(0); overflow=false;
                    } else if(c!='\r'&&!overflow) { if(line.length()<200)line.append((char)c);else overflow=true; }
                }
            }
            now=System.nanoTime(); boolean any=false;
            for(int i=0;i<5;i++) {
                if(seen[i]!=0 && now-seen[i]>=3*SECOND) { seen[i]=0;states[i]=PortState.UNKNOWN; }
                if(seen[i]!=0)any=true;
            }
            if(verified&&any) {
                wasOnline=true;
                state=new State(Link.ONLINE,List.copyOf(Arrays.asList(states)),name,"");
            } else {
                if(wasOnline)throw new IllegalStateException("Блок перестал отвечать");
                if(now-opened>=6*SECOND) { publish(Link.UNRECOGNIZED,name,"Нет корректного ответа CUS"); return false; }
                publish(Link.WAITING,name,"Ожидание ответа блока");
            }
            Thread.sleep(10);
        }
        return true;
    }

    interface Backend { List<PortOption> devices(); Connection open(String name); }
    interface Connection extends AutoCloseable {
        int write(byte[] data); int available(); int read(byte[] data,int count); boolean isOpen();
        @Override void close();
    }
    private static final Backend NATIVE=new Backend() {
        public List<PortOption> devices() {
            return Arrays.stream(SerialPort.getCommPorts()).map(p->{
                String friendly=Objects.requireNonNullElse(p.getDescriptivePortName(),"").strip();
                String description=Objects.requireNonNullElse(p.getPortDescription(),"").strip();
                return new PortOption(p.getSystemPortName(),friendly.isBlank()?description:
                    (description.isBlank()||friendly.contains(description)?friendly:friendly+" · "+description),p.getVendorID());
            })
                .sorted(Comparator.comparing(PortOption::name)).toList();
        }
        public Connection open(String name) {
            SerialPort p=SerialPort.getCommPort(name);
            p.setComPortParameters(115200,8,SerialPort.ONE_STOP_BIT,SerialPort.NO_PARITY);
            p.setComPortTimeouts(SerialPort.TIMEOUT_NONBLOCKING,0,0);
            if(!p.openPort())throw new IllegalStateException("Не удалось открыть "+name+" (возможно, устройство занято)");
            return new Connection() {
                public int write(byte[] data){return p.writeBytes(data,data.length);}
                public int available(){return p.bytesAvailable();}
                public int read(byte[] data,int count){return p.readBytes(data,count);}
                public boolean isOpen(){return p.isOpen();}
                public void close(){p.closePort();}
            };
        }
    };
}
