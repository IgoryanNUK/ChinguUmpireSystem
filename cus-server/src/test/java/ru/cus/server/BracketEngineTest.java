package ru.cus.server;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.BracketEngine.*;
class BracketEngineTest {
    static List<UUID> entries(int n){return java.util.stream.IntStream.range(0,n).mapToObj(i->new UUID(0,i+1)).toList();}
    @Test void olympicInvariants(){
        for(int n=2;n<=128;n++) {if(n==3||n==4)continue;for(boolean bronze:new boolean[]{false,true}){
            var p=draw(entries(n),bronze,new Random(n));var r=resolve(p.slots(),p.matches());int size=p.slots().size();
            assertEquals(Format.OLYMPIC,p.format());assertEquals(n,new HashSet<>(p.slots().stream().filter(Objects::nonNull).toList()).size());
            assertEquals(size-n,(int)r.values().stream().filter(x->x.status()==State.BYE).count());
            assertEquals(n-1+(bronze&&n>2?1:0),p.matches().size()-(size-n));
            assertEquals(bronze&&n>2,p.thirdPlaceMatch());
            for(var m:p.matches())if(m.stage()==Stage.BRONZE){assertEquals(Outcome.LOSER,m.red().outcome());assertEquals(Outcome.LOSER,m.blue().outcome());}
        }}
    }
    @Test void roundRobinEveryPairOnce(){for(int n:new int[]{3,4}){
        var p=draw(entries(n),true,new Random(12));assertEquals(Format.ROUND,p.format());assertEquals(false,p.thirdPlaceMatch());assertEquals(n*(n-1)/2,p.matches().size());
        var pairs=new HashSet<Set<Integer>>();var rounds=new HashMap<Integer,Set<Integer>>();for(var m:p.matches()){
            assertEquals(true,pairs.add(Set.of(m.red().position(),m.blue().position())));
            var used=rounds.computeIfAbsent(m.round(),k->new HashSet<>());assertEquals(true,used.add(m.red().position()));assertEquals(true,used.add(m.blue().position()));
        }
        assertEquals(true,resolve(p.slots(),p.matches()).values().stream().allMatch(r->r.status()==State.READY));
    }}
    @Test void byePropagationAndSlotValidation(){
        var p=draw(entries(5),true,new Random(2));var r=resolve(p.slots(),p.matches());assertEquals(3,(int)r.values().stream().filter(x->x.status()==State.BYE).count());
        assertEquals(2,(int)r.values().stream().filter(x->x.status()==State.READY).count());
        var swap=new ArrayList<>(p.slots());Collections.swap(swap,0,1);validateSlots(p.slots(),swap,p.matches());
        var invalid=new ArrayList<>(p.slots());invalid.set(0,new UUID(1,1));assertThrows(IllegalArgumentException.class,()->validateSlots(p.slots(),invalid,p.matches()));
        var doubleBye=new ArrayList<>(p.slots());doubleBye.sort(Comparator.nullsFirst(Comparator.naturalOrder()));assertThrows(IllegalArgumentException.class,()->validateSlots(p.slots(),doubleBye,p.matches()));
        assertThrows(IllegalArgumentException.class,()->draw(entries(1),false,new Random(2)));
    }
}
