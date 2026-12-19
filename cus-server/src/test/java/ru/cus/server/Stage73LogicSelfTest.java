package ru.cus.server;

import java.util.*;
import java.math.BigDecimal;
import static ru.cus.server.BracketEngine.*;
import static ru.cus.server.MatchEngine.*;

public final class Stage73LogicSelfTest {
    public static void main(String[] args) {
        UUID club1=UUID.randomUUID(),club2=UUID.randomUUID();
        for(int seed=0;seed<50;seed++){
            var ids=new ArrayList<UUID>();var affiliations=new HashMap<UUID,Affinity>();
            for(int i=0;i<8;i++){UUID id=UUID.randomUUID();ids.add(id);affiliations.put(id,new Affinity(i<4?club1:club2,i<4?club1:club2));}
            var plan=draw(ids,false,new Random(seed),affiliations);
            check(plan.slots().subList(0,4).stream().filter(e->affiliations.get(e).club().equals(club1)).count()==2,"club balance");
            for(int i=0;i<8;i+=2)check(!affiliations.get(plan.slots().get(i)).club().equals(affiliations.get(plan.slots().get(i+1)).club()),"club separation");
            for(UUID id:ids)affiliations.put(id,new Affinity(club1,affiliations.get(id).coach()));
            plan=draw(ids,false,new Random(seed),affiliations);
            for(int i=0;i<8;i+=2)check(!affiliations.get(plan.slots().get(i)).coach().equals(affiliations.get(plan.slots().get(i+1)).coach()),"coach separation");
        }
        for(int n=5;n<=17;n++){
            List<UUID> entries=java.util.stream.IntStream.range(0,n).mapToObj(i->UUID.randomUUID()).toList();
            var aff=new HashMap<UUID,Affinity>();for(UUID e:entries)aff.put(e,new Affinity(club1,null));
            var p=draw(entries,true,new Random(n),aff);
            check(new HashSet<>(p.slots().stream().filter(Objects::nonNull).toList()).equals(new HashSet<>(entries)),"all athletes once");
            for(int i=0;i<p.slots().size();i+=2)check(p.slots().get(i)!=null||p.slots().get(i+1)!=null,"no empty first-round pair");
        }
        validate(Format.OLYMPIC,Stage.MAIN,new Score(Result.RED_WIN,5,0,Decision.JUDGES,true,null),5);
        validate(Format.ROUND,Stage.MAIN,new Score(Result.BLUE_WIN,2,3,Decision.JUDGES,true,null),5);
        reject(()->validate(Format.OLYMPIC,Stage.MAIN,new Score(Result.RED_WIN,4,0,Decision.JUDGES,true,null),5));
        reject(()->validate(Format.ROUND,Stage.MAIN,new Score(Result.DRAW,2,2,Decision.JUDGES,true,null),5));
        reject(()->validate(Format.OLYMPIC,Stage.MAIN,new Score(Result.RED_WIN,4,1,Decision.JUDGES,true,null),4));
        check(CategoryDisplay.title("SPARRING","MALE",10,11,"GUP_4","DAN_9",new BigDecimal("26"),new BigDecimal("32")).equals("Массоги · М, 10–11 лет · 4 гып и выше · до 32 кг"),"title");
        check(CategoryDisplay.title("SPARRING","FEMALE",8,9,"GUP_8","GUP_7",new BigDecimal("32"),null).endsWith("свыше 32 кг"),"open weight");
        System.out.println("Stage73LogicSelfTest passed");
    }
    private static void reject(Runnable op){try{op.run();throw new AssertionError("Expected validation failure");}catch(IllegalArgumentException expected){}}
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
