package ru.cus.scoring;

import java.util.concurrent.atomic.AtomicLong;
import static ru.cus.scoring.FightEngine.*;

/** Run directly with java; no test dependency required. */
public final class FightEngineSelfTest {
    private static void check(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
    public static void main(String[] args) {
        var clock = new AtomicLong();
        var p = new Participant("A", ""); var q = new Participant("B", "");
        var e = new FightEngine(p, q, new Config(2, 2, 1, 1), clock::get);
        check(!e.acceptJudgePress(1, Corner.RED), "no input while stopped");
        e.start();
        for (int i=0;i<4;i++) check(e.acceptJudgePress(1, Corner.RED), "press");
        e.acceptJudgePress(2, Corner.BLUE); e.acceptJudgePress(3, Corner.BLUE);
        e.acceptJudgePress(4, Corner.RED); e.acceptJudgePress(4, Corner.BLUE);
        check(e.snapshot().redVotes()==1 && e.snapshot().blueVotes()==2, "votes/tie");
        check(e.snapshot().judges().getFirst().red()==4, "four presses");
        check(!e.acceptJudgePress(5, Corner.RED), "bad judge");
        e.changeSanction(Corner.RED, Sanction.REMARK, 1);
        e.changeSanction(Corner.RED, Sanction.WARNING, 1);
        e.changeSanction(Corner.RED, Sanction.REMARK, -1);
        check(!e.changeSanction(Corner.RED, Sanction.REMARK, -1), "no negative");
        check(e.snapshot().redWarnings()==1 && e.snapshot().redRemarks()==0, "independent sanctions");
        clock.set(2_000_000_000L);
        check(e.snapshot().phase()==Phase.BREAK && e.snapshot().running(), "auto break");
        check(!e.acceptJudgePress(1, Corner.BLUE), "break input rejected");
        clock.set(3_000_000_000L);
        check(e.snapshot().round()==2 && e.snapshot().running() && e.snapshot().remaining()==2, "round auto starts");
        e.start(); clock.set(3_400_000_000L); e.pause(); clock.set(5_000_000_000L); e.start();
        clock.set(6_600_000_000L); check(e.snapshot().remaining()==0, "pause preserves subsecond time");
        var delayed = new FightEngine(p, q, new Config(3, 2, 1, 1), clock::get);
        clock.set(0); delayed.start(); clock.set(7_500_000_000L);
        check(delayed.snapshot().round()==3 && delayed.snapshot().running() && delayed.snapshot().remaining()==1, "delayed tick catches up");
        clock.set(8_000_000_000L); check(!delayed.snapshot().running(), "last round ends");
        e.extraRound(); check(e.snapshot().phase()==Phase.EXTRA && !e.snapshot().running(), "extra armed");
        e.start(); e.finish(Outcome.RED_WIN);
        check(!e.acceptJudgePress(1, Corner.BLUE) && !e.snapshot().running(), "finished immutable");
        check(e.snapshot().redVotes()+e.snapshot().blueVotes()<=4, "vote invariant");
        System.out.println("FightEngine self-test OK");
    }
}
