package ru.cus.scoring;

import java.util.concurrent.atomic.AtomicLong;
import static ru.cus.scoring.FightEngine.*;

public final class FightConfigurationSelfTest {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        var clock=new AtomicLong();
        var a=new Participant("А","A");var b=new Participant("Б","B");
        var engine=new FightEngine(a,b,new Config(1,120,60,30),clock::get);
        engine.configure(new Config(2,90,30,45));
        check(engine.snapshot().remaining()==90&&!engine.snapshot().running(),"before start");
        engine.start();engine.acceptJudgePress(1,Corner.RED);engine.acceptJudgePress(1,Corner.RED);
        engine.acceptJudgePress(2,Corner.BLUE);
        engine.changeSanction(Corner.RED,Sanction.WARNING,1);
        clock.set(12_500_000_000L);engine.pause();
        var original=engine.snapshot();
        engine.configure(new Config(3,120,20,45));
        var adjusted=engine.snapshot();
        check(adjusted.remaining()==108&&adjusted.round()==1&&!adjusted.running(),"elapsed time preserved");
        check(adjusted.judges().equals(original.judges())&&adjusted.events().equals(original.events()),"no reset");
        check(adjusted.redWarnings()==1,"sanction retained");
        engine.swapCorners();
        check(engine.snapshot().equals(adjusted.swapped()),"all physical fields swapped");
        check(engine.snapshot().swapped().equals(adjusted),"original protocol assignment");
        engine.swapCorners();check(engine.snapshot().equals(adjusted),"swap twice");
        engine.start();clock.addAndGet(500_000_000L);engine.pause();
        check(engine.snapshot().remaining()==107,"fraction retained");
        engine.setRemainingSeconds(43);
        check(engine.snapshot().remaining()==43,"corrected time");
        engine.configure(new Config(3,30,20,45));
        check(engine.snapshot().remaining()==0&&!engine.snapshot().running(),"shorten below elapsed");
        engine.advance();engine.pause();check(engine.snapshot().phase()==Phase.BREAK,"advance at zero");
        engine.configure(new Config(3,30,5,45));
        check(engine.snapshot().remaining()==5&&engine.snapshot().phase()==Phase.BREAK,"break adjustment");
        engine.advance();engine.pause();check(engine.snapshot().round()==2,"round two");
        try{engine.configure(new Config(1,30,5,45));throw new AssertionError("past round removed");}
        catch(IllegalArgumentException expected){}
        engine.advance();engine.pause();
        engine.configure(new Config(2,30,5,45));
        check(engine.snapshot().phase()==Phase.ROUND&&engine.snapshot().round()==2&&engine.snapshot().remaining()==0,"no more rounds");
        engine.extraRound();engine.configure(new Config(2,30,5,60));
        check(engine.snapshot().phase()==Phase.EXTRA&&engine.snapshot().remaining()==60,"extra adjustment");
        engine.finish(Outcome.RED_WIN);
        try{engine.configure(Config.defaults());throw new AssertionError("finished config");}catch(IllegalStateException expected){}
        try{engine.swapCorners();throw new AssertionError("finished corners");}catch(IllegalStateException expected){}
        var noBreak=new FightEngine(a,b,new Config(20,1,0,1),clock::get);
        noBreak.start();clock.addAndGet(1_000_000_000L);
        check(noBreak.snapshot().round()==2&&noBreak.snapshot().phase()==Phase.ROUND&&noBreak.snapshot().remaining()==1,"server accepts zero breaks and 20 rounds");
        var longRound=new FightEngine(a,b,new Config(2,3600,3600,3600),clock::get);
        check(longRound.snapshot().remaining()==3600,"server accepts 60 min");
        System.out.println("FightConfigurationSelfTest passed");
    }
}
