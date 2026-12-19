package ru.cus.scoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/** Single-owner state machine. Call all methods on one thread (FX thread in the client). */
public final class FightEngine {
    public enum Corner { RED, BLUE;
        public Corner opposite(){return this==RED?BLUE:RED;}
    }
    public enum Sanction { REMARK, WARNING }
    public enum Phase { ROUND, BREAK, EXTRA }
    public enum Outcome { RED_WIN, BLUE_WIN, DRAW, RED_DISQUALIFIED, BLUE_DISQUALIFIED;
        public Outcome opposite(){return switch(this){
            case RED_WIN -> BLUE_WIN; case BLUE_WIN -> RED_WIN; case DRAW -> DRAW;
            case RED_DISQUALIFIED -> BLUE_DISQUALIFIED; case BLUE_DISQUALIFIED -> RED_DISQUALIFIED;
        };}
    }
    public record Participant(String name, String club) {
        public Participant {
            name = Objects.requireNonNull(name).strip();
            club = Objects.requireNonNullElse(club, "").strip();
            if (name.isEmpty()) throw new IllegalArgumentException("Укажите имя спортсмена");
        }
    }
    public record Config(int rounds, int roundSeconds, int breakSeconds, int extraSeconds) {
        public static final int MAX_ROUNDS=20, MAX_SECONDS=3600;
        public Config {
            if (rounds < 1 || rounds > MAX_ROUNDS || roundSeconds < 1 || roundSeconds > MAX_SECONDS ||
                    breakSeconds < 0 || breakSeconds > MAX_SECONDS || extraSeconds < 1 || extraSeconds > MAX_SECONDS)
                throw new IllegalArgumentException("Некорректная длительность или количество раундов");
        }
        public static Config defaults() { return new Config(2, 120, 60, 60); }
    }
    public record JudgeScore(int red, int blue) {}
    public record Event(int secondsRemaining, Corner corner, String text) {}
    public record Snapshot(Participant red, Participant blue, Config config, Phase phase,
                           int round, int extra, int remaining, boolean running, boolean finished,
                           boolean started, Outcome outcome, List<JudgeScore> judges,
                           int redVotes, int blueVotes, int redRemarks, int blueRemarks,
                           int redWarnings, int blueWarnings, List<Event> events) {
        public Snapshot { judges = List.copyOf(judges); events = List.copyOf(events); }
        /** Convert the physical corner assignment to the original protocol assignment, and vice versa. */
        public Snapshot swapped(){
            return new Snapshot(blue,red,config,phase,round,extra,remaining,running,finished,started,
                    outcome==null?null:outcome.opposite(),
                    judges.stream().map(j->new JudgeScore(j.blue(),j.red())).toList(),
                    blueVotes,redVotes,blueRemarks,redRemarks,blueWarnings,redWarnings,
                    events.stream().map(FightEngine::swappedEvent).toList());
        }
    }
    private static final long SECOND = 1_000_000_000L;
    private final LongSupplier clock;
    private Participant red, blue;
    private Config config;
    // Raw points from judge presses; sanctions are applied only in the effective score.
    private final int[][] scores = new int[4][2];
    private final int[][] penalties = new int[2][2];
    private final List<Event> events = new ArrayList<>();
    private Phase phase = Phase.ROUND;
    private int round = 1, extra;
    private long remaining, deadline, activeSince;
    private boolean running, started;
    private Outcome outcome;

    public FightEngine(Participant red, Participant blue, Config config) {
        this(red, blue, config, System::nanoTime);
    }
    public FightEngine(Participant red, Participant blue, Config config, LongSupplier clock) {
        this.red = Objects.requireNonNull(red); this.blue = Objects.requireNonNull(blue);
        this.config = Objects.requireNonNull(config); this.clock = Objects.requireNonNull(clock);
        remaining = config.roundSeconds * SECOND;
    }
    public void start() {
        tick();
        if (outcome != null || running || remaining <= 0) return;
        activeSince = clock.getAsLong();
        deadline = activeSince + remaining;
        running = true; started = true;
    }
    public void pause() { tick(); running = false; }
    public void tick() {
        if (!running) return;
        long now = clock.getAsLong();
        while (running) {
            remaining = Math.max(0, deadline - now);
            if (remaining > 0) return;
            if (phase == Phase.ROUND && round < config.rounds) {
                phase = Phase.BREAK;
                deadline += config.breakSeconds * SECOND;
            } else if (phase == Phase.BREAK) {
                phase = Phase.ROUND; round++;
                activeSince = deadline; // exact end of the break, not the next FX refresh
                deadline += config.roundSeconds * SECOND;
            } else {
                running = false;
            }
        }
    }
    /** Advance an ordinary round or break early. Break starts automatically, next round starts automatically. */
    public void advance() {
        tick();
        if (outcome != null) return;
        if (phase == Phase.ROUND && round < config.rounds) {
            phase = Phase.BREAK; remaining = config.breakSeconds * SECOND;
            activeSince = clock.getAsLong(); deadline = activeSince + remaining; running = true; started = true;
        } else if (phase == Phase.BREAK) {
            phase = Phase.ROUND; round++; remaining = config.roundSeconds * SECOND;
            activeSince = clock.getAsLong(); deadline = activeSince + remaining; running = true; started = true;
        } else { remaining = 0; running = false; started = true; }
    }
    /** Extra round is armed, not started; individual scores are retained. */
    public void extraRound() {
        tick();
        if (outcome != null || running || remaining > 0 || phase == Phase.BREAK ||
                (phase == Phase.ROUND && round < config.rounds)) return;
        phase = Phase.EXTRA; extra++; remaining = config.extraSeconds * SECOND;
    }
    public void setRemainingSeconds(int seconds) {
        tick();
        if (outcome != null || seconds < 0 || seconds > Config.MAX_SECONDS) return;
        running = false; remaining = seconds * SECOND;
        if (seconds == 0) advance();
    }
    /** Change fight rules while retaining the current round, elapsed time and scores.
     * Newly configured phase length changes the remaining time by the duration difference.
     * A shortened phase that has already elapsed stays paused at zero until explicitly advanced.
     */
    public void configure(Config next) {
        Objects.requireNonNull(next);pause();
        if(outcome!=null)throw new IllegalStateException("Бой уже завершён");
        if(next.rounds()<round)throw new IllegalArgumentException("Число раундов не может быть меньше текущего");
        if(phase==Phase.EXTRA&&next.rounds()!=round)
            throw new IllegalArgumentException("В дополнительном раунде можно менять длительности, число основных раундов уже определено");
        int oldDuration=duration(config),newDuration=duration(next);
        if(phase==Phase.BREAK&&round==next.rounds()){
            phase=Phase.ROUND;
            remaining=0;
        }else{
            remaining=Math.max(0,Math.min(Config.MAX_SECONDS*SECOND,remaining+(newDuration-oldDuration)*SECOND));
        }
        config=next;
    }
    private int duration(Config value){
        return switch(phase){case ROUND->value.roundSeconds();case BREAK->value.breakSeconds();case EXTRA->value.extraSeconds();};
    }
    private static Event swappedEvent(Event e){
        return new Event(e.secondsRemaining(),e.corner().opposite(),e.text());
    }
    /** Pause before changing physical colors. Every existing point and sanction follows its athlete. */
    public void swapCorners(){
        pause();if(outcome!=null)throw new IllegalStateException("Бой уже завершён");
        var previous=red;red=blue;blue=previous;
        for(var score:scores){int n=score[0];score[0]=score[1];score[1]=n;}
        var p=penalties[0];penalties[0]=penalties[1];penalties[1]=p;
        events.replaceAll(FightEngine::swappedEvent);
    }
    /** Shared input boundary for demo buttons and future ESP adapter. One press = one point. */
    public boolean acceptJudgePress(int judgeNumber, Corner corner) {
        return acceptJudgePressAt(judgeNumber,corner,clock.getAsLong());
    }
    /** Reject inputs received before the current active interval (e.g. at the end of a break).
     * receivedNanos must use the same monotonic clock as this engine. Never backdate a completed interval. */
    public boolean acceptJudgePressAt(int judgeNumber, Corner corner, long receivedNanos) {
        Objects.requireNonNull(corner); tick();
        if (judgeNumber < 1 || judgeNumber > 4 || !running || phase == Phase.BREAK || outcome != null) return false;
        if(receivedNanos-activeSince<0 || receivedNanos-deadline>=0 || receivedNanos-clock.getAsLong()>0) return false;
        scores[judgeNumber - 1][corner.ordinal()]++;
        event(corner, "№ " + judgeNumber); return true;
    }
    public boolean changeSanction(Corner corner, Sanction sanction, int delta) {
        Objects.requireNonNull(corner); Objects.requireNonNull(sanction); tick();
        if (outcome != null || (delta != 1 && delta != -1)) return false;
        int c = corner.ordinal(), s = sanction.ordinal();
        if (penalties[c][s] + delta < 0) return false;
        penalties[c][s] += delta;
        event(corner, (sanction == Sanction.REMARK ? "Замечание" : "Предупреждение") + (delta < 0 ? " −" : ""));
        return true;
    }
    public void finish(Outcome result) { tick(); if (outcome == null) { running = false; outcome = Objects.requireNonNull(result); } }
    private int seconds() { return (int)((remaining + SECOND - 1) / SECOND); }
    private void event(Corner corner, String text) { events.add(new Event(seconds(), corner, text)); }
    /** Each complete group of three remarks and each warning deduct one point per judge. */
    private int deduction(Corner corner) {
        int[] sanctions = penalties[corner.ordinal()];
        return sanctions[Sanction.REMARK.ordinal()] / 3 + sanctions[Sanction.WARNING.ordinal()];
    }
    public Snapshot snapshot() {
        tick();
        var judges = new ArrayList<JudgeScore>(4); int rv = 0, bv = 0;
        int redDeduction = deduction(Corner.RED), blueDeduction = deduction(Corner.BLUE);
        for (int[] score : scores) {
            int effectiveRed = score[Corner.RED.ordinal()] - redDeduction;
            int effectiveBlue = score[Corner.BLUE.ordinal()] - blueDeduction;
            judges.add(new JudgeScore(effectiveRed, effectiveBlue));
            if (effectiveRed > effectiveBlue) rv++;
            else if (effectiveBlue > effectiveRed) bv++;
        }
        return new Snapshot(red, blue, config, phase, round, extra, seconds(), running, outcome != null,
                started, outcome, judges, rv, bv, penalties[0][0], penalties[1][0],
                penalties[0][1], penalties[1][1], events);
    }
}
