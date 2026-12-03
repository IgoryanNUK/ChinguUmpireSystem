package ru.cus.scoring;
import java.util.concurrent.atomic.AtomicLong;
import static ru.cus.scoring.FightEngine.*;

public final class JudgePressTimingSelfTest {
    private static final long S=1_000_000_000L;
    public static void main(String[] args) {
        AtomicLong time=new AtomicLong(10*S);
        FightEngine e=new FightEngine(new Participant("Red",""),new Participant("Blue",""),new Config(2,2,1,1),time::get);
        check(!e.acceptJudgePressAt(1,Corner.RED,time.get()),"before start");
        e.start();
        check(!e.acceptJudgePressAt(1,Corner.RED,10*S-1),"pre-start queued input");
        check(e.acceptJudgePressAt(1,Corner.RED,time.get()),"active round");
        time.set(11*S); e.pause();
        check(!e.acceptJudgePress(1,Corner.BLUE),"paused");
        time.set(12*S); e.start();
        check(!e.acceptJudgePressAt(1,Corner.BLUE,12*S-1),"input queued during pause");
        check(e.acceptJudgePress(1,Corner.RED),"resumed");
        time.set(13*S); check(e.snapshot().phase()==Phase.BREAK,"automatic break");
        check(!e.acceptJudgePress(1,Corner.BLUE),"break");
        time.set(14*S+20_000_000L); check(e.snapshot().phase()==Phase.ROUND,"automatic round 2");
        check(!e.acceptJudgePressAt(1,Corner.BLUE,14*S-1),"input received just before break end");
        check(e.acceptJudgePressAt(1,Corner.BLUE,14*S+1),"input received after break end");
        check(e.snapshot().judges().getFirst().equals(new JudgeScore(2,1)),"score unchanged by rejected inputs");
        e.finish(Outcome.RED_WIN); check(!e.acceptJudgePress(1,Corner.BLUE),"finished");
        System.out.println("Judge press timing tests passed");
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
