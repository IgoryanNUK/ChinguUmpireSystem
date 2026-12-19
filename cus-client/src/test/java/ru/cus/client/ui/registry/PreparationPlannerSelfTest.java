package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.node.*;
import java.util.*;
import static ru.cus.client.ui.registry.RegistryUi.*;

public final class PreparationPlannerSelfTest {
    private static final JsonNodeFactory F=JsonNodeFactory.instance;
    public static void main(String[] args){
        ObjectNode queue=F.objectNode();var list=queue.putArray("fights");
        list.add(fight("A","B","Массоги · 10–11","READY"));
        var next=fight("C","D","Туль · 8–9","READY");list.add(next);queue.put("nextMatchId",t(next.path("match"),"id"));
        list.add(fight("C","E","Массоги · 8–9","READY")); // same athlete, different entry
        list.add(fight("F","G","Массоги · 12–13","IN_PROGRESS"));
        list.add(fight("H","I","Туль · 12–13","READY"));
        list.add(fight("J","K","Туль · 14–15","READY"));
        var result=PreparationPlanner.select(queue,null);
        check(result.size()==1,"only the explicitly marked pair");
        check(result.getFirst().caption().equals("Туль · 8–9"),"marked match");
        check(result.stream().noneMatch(p->p.caption().contains("Бой")||p.caption().contains("Пулька")),"category-only captions");
        check(PreparationPlanner.select(queue,id(next.path("match"))).isEmpty(),"exclude active fight, no fallback");
        queue.remove("nextMatchId");
        check(PreparationPlanner.select(queue,null).isEmpty(),"no star, no announcements");
        queue.put("nextMatchId",t(list.get(3).path("match"),"id"));
        check(PreparationPlanner.select(queue,null).isEmpty(),"running star not announced");
        queue.put("nextMatchId",UUID.randomUUID().toString());
        check(PreparationPlanner.select(queue,null).isEmpty(),"stale star not announced");
        queue.put("nextMatchId",t(list.get(4).path("match"),"id"));
        check(PreparationPlanner.select(queue,null).getFirst().red().equals("H Имя"),"new star updates announcement");
        System.out.println("PreparationPlannerSelfTest passed");
    }
    private static ObjectNode fight(String r,String b,String category,String state){
        ObjectNode f=F.objectNode(),m=f.putObject("match");
        m.put("id",UUID.randomUUID().toString()).put("status",state).put("redEntryId",UUID.randomUUID().toString()).put("blueEntryId",UUID.randomUUID().toString());
        f.putObject("bracket").put("categoryName",category);f.set("red",person(r));f.set("blue",person(b));return f;
    }
    private static ObjectNode person(String name){return F.objectNode().put("id",UUID.nameUUIDFromBytes(name.getBytes()).toString()).put("lastName",name).put("firstName","Имя").put("middleName","Отчество").put("technicalRank","GUP_8").put("clubName","Чингу");}
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
