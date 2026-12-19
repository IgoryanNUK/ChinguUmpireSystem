package ru.cus.server;

import java.util.*;

/** Read-only default priority: lowest ready round, then bracket and bout order.
 * Manual reordering is a local client preference, not tournament data. */
final class MatFightOrder {
    record Item(UUID id,int round,int bracketOrder,int executionOrder,boolean running) {}
    private static final Comparator<Item> DEFAULT=Comparator.comparingInt(Item::round)
        .thenComparingInt(Item::bracketOrder).thenComparingInt(Item::executionOrder).thenComparing(Item::id);
    static int round(BracketEngine.Stage stage,Integer round,int lastMainRound){
        int n=round==null?1:round;
        return switch(stage){case MAIN->n;case BRONZE->lastMainRound;case TIEBREAK->lastMainRound+n;};
    }
    static List<UUID> order(List<Item> items,UUID marked){
        return items.stream().sorted(Comparator.comparingInt((Item i)->i.running()?0:i.id().equals(marked)?1:2)
            .thenComparing(DEFAULT)).map(Item::id).toList();
    }
}
