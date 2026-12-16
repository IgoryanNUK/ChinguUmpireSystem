package ru.cus.scoring;

import java.util.concurrent.atomic.AtomicLong;
import static ru.cus.scoring.FightEngine.*;

/** Standalone regression test; run with java ru.cus.scoring.SanctionsSelfTest. */
public final class SanctionsSelfTest {
    private static final long S = 1_000_000_000L;
    public static void main(String[] args) {
        AtomicLong clock = new AtomicLong(10*S);
        FightEngine e = new FightEngine(new Participant("Red", ""), new Participant("Blue", ""),
                new Config(2, 2, 1, 1), clock::get);
        e.start();
        int[] red = {12, 9, 14, 7}, blue = {10, 9, 13, 8};
        for (int i = 0; i < 4; i++) {
            for (int p = 0; p < red[i]; p++) check(e.acceptJudgePress(i+1, Corner.RED), "red press");
            for (int p = 0; p < blue[i]; p++) check(e.acceptJudgePress(i+1, Corner.BLUE), "blue press");
        }
        verify(e, red, blue, 0, 0, 2, 1);
        for (int n = 1; n <= 6; n++) {
            check(e.changeSanction(Corner.RED, Sanction.REMARK, 1), "remark");
            int d = n / 3;
            verify(e, red, blue, d, 0, d == 0 ? 2 : d == 1 ? 1 : 0, d == 0 ? 1 : d == 1 ? 2 : 3);
            check(e.snapshot().redRemarks() == n, "remark count retained");
        }
        check(e.changeSanction(Corner.RED, Sanction.WARNING, 1), "warning");
        verify(e, red, blue, 3, 0, 0, 4);
        check(e.changeSanction(Corner.BLUE, Sanction.WARNING, 1), "blue warning");
        verify(e, red, blue, 3, 1, 0, 3);
        check(e.changeSanction(Corner.RED, Sanction.REMARK, -1), "remove sixth remark");
        verify(e, red, blue, 2, 1, 1, 2);
        check(e.changeSanction(Corner.RED, Sanction.WARNING, -1), "remove red warning");
        verify(e, red, blue, 1, 1, 2, 1);
        check(e.changeSanction(Corner.BLUE, Sanction.WARNING, -1), "remove blue warning");
        verify(e, red, blue, 1, 0, 1, 2);
        check(!e.changeSanction(Corner.BLUE, Sanction.WARNING, -1), "no negative sanction count");
        for (int n = 0; n < 5; n++) check(e.changeSanction(Corner.RED, Sanction.REMARK, -1), "remove remark");
        verify(e, red, blue, 0, 0, 2, 1);
        check(!e.changeSanction(Corner.RED, Sanction.REMARK, -1), "no negative remarks");
        check(e.changeSanction(Corner.RED, Sanction.WARNING, 1), "warning before break");
        clock.set(12*S);
        check(e.snapshot().phase() == Phase.BREAK, "break");
        verify(e, red, blue, 1, 0, 1, 2);
        check(!e.acceptJudgePress(1, Corner.RED), "no points in break");
        clock.set(13*S);
        check(e.snapshot().round() == 2, "round two");
        verify(e, red, blue, 1, 0, 1, 2);
        check(e.acceptJudgePress(1, Corner.RED), "press after sanction");
        red[0]++;
        verify(e, red, blue, 1, 0, 1, 2);
        e.finish(Outcome.RED_WIN);
        check(!e.changeSanction(Corner.RED, Sanction.WARNING, -1), "finished fight immutable");
        FightEngine fresh = new FightEngine(new Participant("Red", ""), new Participant("Blue", ""), Config.defaults(), clock::get);
        verify(fresh, new int[4], new int[4], 0, 0, 0, 0);
        check(fresh.changeSanction(Corner.RED, Sanction.WARNING, 1), "deduction with zero raw points");
        verify(fresh, new int[4], new int[4], 1, 0, 0, 4);
        check(fresh.changeSanction(Corner.RED, Sanction.WARNING, -1), "remove deduction from zero raw points");
        verify(fresh, new int[4], new int[4], 0, 0, 0, 0);
        System.out.println("Sanctions tests passed");
    }
    private static void verify(FightEngine e, int[] r, int[] b, int rd, int bd, int rv, int bv) {
        Snapshot s = e.snapshot();
        for (int i = 0; i < 4; i++) check(s.judges().get(i).equals(new JudgeScore(r[i]-rd, b[i]-bd)), "judge " + (i+1));
        check(s.redVotes() == rv && s.blueVotes() == bv, "votes expected " + rv + ":" + bv + ", got " + s.redVotes() + ":" + s.blueVotes());
        check(s.redVotes() + s.blueVotes() <= 4, "vote limit");
    }
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
