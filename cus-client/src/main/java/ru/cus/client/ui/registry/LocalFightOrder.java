package ru.cus.client.ui.registry;

import java.util.*;

/** In-memory per-mat session preference. Reads are reconciled with the latest
 * server snapshot; only ready matches can have a manual position. */
public final class LocalFightOrder {
    private List<UUID> manual=List.of();

    public List<UUID> reconcile(List<UUID> defaultReady,UUID marked){
        var rank=new HashMap<UUID,Integer>();
        for(int i=0;i<defaultReady.size();i++)rank.put(defaultReady.get(i),i);
        // Completed, cancelled, running, and moved-away bouts must drop out.
        manual=manual.stream().filter(rank::containsKey).toList();
        var result=new ArrayList<>(manual);
        for(UUID id:defaultReady){
            if(result.contains(id))continue;
            int pos=0;
            while(pos<result.size()&&rank.get(result.get(pos))<rank.get(id))pos++;
            result.add(pos,id);
        }
        // Star is an independent server flag, not a local manual position.
        if(marked!=null&&result.remove(marked))result.addFirst(marked);
        return List.copyOf(result);
    }

    /** Reject a drop if the ready list changed while the mouse was in flight. */
    public boolean set(List<UUID> proposed,List<UUID> current,UUID marked){
        if(proposed.size()!=current.size()||!new HashSet<>(proposed).equals(new HashSet<>(current)))return false;
        if(marked!=null&&current.contains(marked)&&!marked.equals(proposed.getFirst()))return false;
        var updated=new ArrayList<>(proposed);
        if(marked!=null&&updated.remove(marked)){
            // Preserve a previously chosen position if the star is later removed.
            int former=manual.indexOf(marked);
            if(former>=0)updated.add(Math.min(former,updated.size()),marked);
        }
        manual=List.copyOf(updated);
        return true;
    }
}
