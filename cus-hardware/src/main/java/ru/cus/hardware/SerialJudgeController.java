package ru.cus.hardware;

import com.fazecast.jSerialComm.SerialPort;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import static ru.cus.hardware.CusProtocol.*;

/** One worker owns the COM port. The JavaFX thread consumes immutable status snapshots and presses. */
public final class SerialJudgeController implements AutoCloseable {
    public enum Link { OPENING, WAITING, ONLINE, LOST, CLOSED }
    public record State(Link link, List<PortState> judges, String detail) {}
    public record Received(Press press, long receivedNanos) {}
    private static final long SECOND = 1_000_000_000L;
    private static final byte[] STATUS = "STATUS\n".getBytes(StandardCharsets.US_ASCII);
    private final String portName;
    private final ConcurrentLinkedQueue<Received> presses = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pending = new AtomicInteger();
    private volatile boolean stopping;
    private volatile State state = new State(Link.OPENING, unknown(), "");
    private final Thread worker;

    public SerialJudgeController(String portName) {
        this.portName = portName;
        worker = new Thread(this::run, "cus-serial-"+portName);
        worker.setDaemon(true);
        worker.start();
    }
    public static List<String> ports() { return Arrays.stream(SerialPort.getCommPorts()).map(SerialPort::getSystemPortName).sorted().toList(); }
    private static List<PortState> unknown() { return java.util.Collections.nCopies(5, PortState.UNKNOWN); }
    public State state() { return state; }
    public Received poll() { Received r=presses.poll(); if(r!=null)pending.decrementAndGet(); return r; }
    public void discardPresses() { while(poll()!=null) {} }
    @Override public void close() { stopping=true; worker.interrupt(); }

    private void run() {
        SerialPort port=null;
        try {
            port=SerialPort.getCommPort(portName);
            port.setComPortParameters(115200,8,SerialPort.ONE_STOP_BIT,SerialPort.NO_PARITY);
            port.setComPortTimeouts(SerialPort.TIMEOUT_NONBLOCKING,0,0);
            if(!port.openPort()) throw new IllegalStateException("Не удалось открыть "+portName);
            PortState[] states=new PortState[5]; Arrays.fill(states,PortState.UNKNOWN);
            long[] seen=new long[5];
            long nextQuery=0;
            state=new State(Link.WAITING,unknown(),portName);
            byte[] buf=new byte[512]; StringBuilder line=new StringBuilder(); boolean overflow=false;
            while(!stopping) {
                long now=System.nanoTime();
                if(now-nextQuery>=0 || nextQuery==0) {
                    if(port.writeBytes(STATUS,STATUS.length)!=STATUS.length) throw new IllegalStateException("Ошибка отправки STATUS");
                    nextQuery=now+SECOND;
                }
                int available=port.bytesAvailable();
                if(available<0 || !port.isOpen()) throw new IllegalStateException("COM-порт отключён");
                if(available>0) {
                    int n=port.readBytes(buf,Math.min(available,buf.length));
                    if(n<0) throw new IllegalStateException("Ошибка чтения COM-порта");
                    for(int i=0;i<n;i++) {
                        int c=buf[i]&255;
                        if(c=='\n') {
                            if(!overflow) {
                                Event e=CusProtocol.parse(line.toString()).orElse(null);
                                if(e==null && line.toString().startsWith("STATUS,"))System.err.println("CUS: unknown status: "+line);
                                long received=System.nanoTime();
                                if(e instanceof Ready) { Arrays.fill(states,PortState.UNKNOWN); Arrays.fill(seen,0); discardPresses(); nextQuery=0; }
                                else if(e instanceof Status s) { states[s.judge()-1]=s.state(); seen[s.judge()-1]=received; }
                                else if(e instanceof Press p && states[p.judge()-1]==PortState.CONNECTED && seen[p.judge()-1]!=0 && received-seen[p.judge()-1]<3*SECOND) {
                                    if(pending.incrementAndGet()>4096) { pending.decrementAndGet(); throw new IllegalStateException("Переполнение очереди сигналов"); }
                                    presses.add(new Received(p,received));
                                }
                            }
                            line.setLength(0); overflow=false;
                        } else if(c!='\r' && !overflow) { if(line.length()<200)line.append((char)c);else overflow=true; }
                    }
                }
                now=System.nanoTime(); boolean any=false;
                for(int i=0;i<5;i++) { if(seen[i]!=0 && now-seen[i]>=3*SECOND) { seen[i]=0; states[i]=PortState.UNKNOWN; } if(seen[i]!=0)any=true; }
                state=new State(any?Link.ONLINE:Link.WAITING,List.copyOf(Arrays.asList(states)),portName);
                Thread.sleep(10);
            }
        } catch(InterruptedException ex) { Thread.currentThread().interrupt(); }
        catch(Exception | LinkageError ex) { state=new State(Link.LOST,unknown(),ex.getMessage()==null?ex.getClass().getSimpleName():ex.getMessage()); }
        finally { if(port!=null && port.isOpen())port.closePort(); discardPresses(); if(stopping)state=new State(Link.CLOSED,unknown(),portName); }
    }
}
