package ru.cus.client.ui.registry;

import java.util.*;

/** Drag semantics independent of JavaFX. Running bouts are not in the ready list;
 * an explicitly starred next bout remains pinned first until unmarked. */
final class FightQueueReorder {
    static List<UUID> move(List<UUID> ready,UUID source,UUID target,boolean after,UUID marked){
        if(source==null||target==null||source.equals(target)||source.equals(marked)||!ready.contains(source)||!ready.contains(target))return List.of();
        var order=new ArrayList<>(ready);order.remove(source);
        int i=order.indexOf(target);order.add(i+(after?1:0),source);
        if(order.equals(ready)||(marked!=null&&!marked.equals(order.getFirst())))return List.of();
        return List.copyOf(order);
    }
}
