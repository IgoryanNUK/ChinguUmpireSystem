package ru.cus.client.ui.referee;

import ru.cus.scoring.FightEngine.Participant;
import ru.cus.scoring.FightEngine.Outcome;
import java.util.Objects;

/** A local, editable four-person demonstration bracket. No server dependency. */
public final class DemoBracket {
    public record Result(Participant winner, String score, Outcome outcome) {}
    private final Participant[] slots = {
            new Participant("Иванов Артём", "Чингу"), new Participant("Петров Максим", "Спарта"),
            new Participant("Сидоров Никита", "Чингу"), new Participant("Кузнецов Илья", "Тайфун")};
    private final Result[] results = new Result[3];
    private boolean finalSwapped;
    public Participant participant(int match, boolean red) {
        if (match < 2) return slots[match * 2 + (red ? 0 : 1)];
        int source = red != finalSwapped ? 0 : 1;
        return results[source] == null ? null : results[source].winner();
    }
    public boolean ready(int match) { return participant(match, true) != null && participant(match, false) != null; }
    public Result result(int match) { return results[match]; }
    public Participant slot(int index) { return slots[index]; }
    public void edit(Participant[] entries) {
        if (entries.length != 4) throw new IllegalArgumentException();
        for (Participant p : entries) Objects.requireNonNull(p);
        System.arraycopy(entries, 0, slots, 0, 4);
        java.util.Arrays.fill(results, null); finalSwapped = false;
    }
    public void clearResult(int match) {
        results[match] = null;
        if (match < 2) results[2] = null;
    }
    public void swap(int match) {
        if (results[match] != null) throw new IllegalStateException("Сначала повторите бой");
        if (match == 2) finalSwapped = !finalSwapped;
        else { int i = match*2; Participant p = slots[i]; slots[i]=slots[i+1]; slots[i+1]=p; }
    }
    public void finish(int match, Outcome outcome, String score) {
        if (!ready(match) || outcome == Outcome.DRAW) throw new IllegalArgumentException("Для сетки нужен победитель");
        boolean red = outcome == Outcome.RED_WIN || outcome == Outcome.BLUE_DISQUALIFIED;
        results[match] = new Result(participant(match, red), score, outcome);
        if (match < 2) results[2] = null;
    }
}
