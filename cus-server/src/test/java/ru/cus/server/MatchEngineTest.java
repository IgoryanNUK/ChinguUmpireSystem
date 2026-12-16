package ru.cus.server;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.BracketEngine.*;
import static ru.cus.server.MatchEngine.*;
class MatchEngineTest {
    private static UUID id(int n){return new UUID(0,n);}
    private static Score red(){return new Score(Result.RED_WIN,3,1,Decision.JUDGES,true,null);}
    @Test void olympicProgressionAndDependencies(){
        for(int n=2;n<=64;n++)if(n!=3&&n!=4)for(boolean bronze:new boolean[]{false,true}){
            final int size=n;var entries=java.util.stream.IntStream.rangeClosed(1,n).mapToObj(MatchEngineTest::id).toList();
            var p=BracketEngine.draw(entries,bronze,new Random(n));var accepted=new HashMap<Integer,Accepted>();
            for(var m:p.matches()){
                var r=MatchEngine.resolve(p.slots(),p.matches(),accepted,Set.of()).get(m.number());
                if(r.status()==State.BYE)continue;
                assertEquals(State.READY,r.status());accepted.put(m.number(),new Accepted(r.redEntryId(),r.blueEntryId(),red()));
            }
            assertEquals(size-1+(p.thirdPlaceMatch()?1:0),accepted.size());
            var resolved=MatchEngine.resolve(p.slots(),p.matches(),accepted,Set.of());
            assertTrue(resolved.values().stream().allMatch(r->r.status()==State.BYE||r.status()==State.COMPLETED));
            var first=p.matches().getFirst();var affected=MatchEngine.affected(p.matches(),first.number());assertTrue(affected.contains(first.number()));assertTrue(affected.contains(p.matches().getLast().number()));
        }
    }
    @Test void votesAndRoundStandings(){
        var a=id(1);var b=id(2);var c=id(3);
        var draw=new Score(Result.DRAW,2,2,Decision.JUDGES,true,null);
        var noShow=new Score(Result.RED_WIN,null,null,Decision.NO_SHOW,false,"Absent");
        var s=MatchEngine.standings(List.of(a,b,c),List.of(new Accepted(a,b,red()),new Accepted(b,c,draw),new Accepted(a,c,noShow)));
        assertEquals(new Standing(a,2,3,1,1,false),s.get(0));assertEquals(new Standing(c,1,2,1,3,false),s.get(2));
        assertEquals(new Standing(b,1,3,2,2,false),s.get(1));
        var ties=MatchEngine.standings(List.of(a,b,c),List.of(new Accepted(a,b,draw),new Accepted(b,c,draw),new Accepted(c,a,draw)));
        assertTrue(ties.stream().allMatch(x->x.tied()&&x.place()==1&&x.points()==2&&x.votes()==4));
    }
    @Test void resultValidation(){
        var draw=new Score(Result.DRAW,2,2,Decision.JUDGES,true,null);
        assertEquals(draw,MatchEngine.validate(Format.ROUND,Stage.MAIN,draw));
        assertThrows(IllegalArgumentException.class,()->MatchEngine.validate(Format.OLYMPIC,Stage.MAIN,draw));
        assertThrows(IllegalArgumentException.class,()->MatchEngine.validate(Format.ROUND,Stage.MAIN,new Score(Result.RED_WIN,1,3,Decision.JUDGES,true,null)));
        assertThrows(IllegalArgumentException.class,()->MatchEngine.validate(Format.ROUND,Stage.MAIN,new Score(Result.RED_WIN,3,1,Decision.DISQUALIFICATION,true,"DQ")));
        var dq=new Score(Result.RED_WIN,4,0,Decision.DISQUALIFICATION,true,"DQ");assertEquals(dq,MatchEngine.validate(Format.ROUND,Stage.MAIN,dq));
        assertThrows(IllegalArgumentException.class,()->MatchEngine.validate(Format.ROUND,Stage.MAIN,new Score(Result.RED_WIN,4,0,Decision.NO_SHOW,false,"Absent")));
    }
}
