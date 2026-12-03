package ru.cus.client.ui.referee;
import static ru.cus.scoring.FightEngine.*;

public final class DemoBracketSelfTest {
    private static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    public static void main(String[] args){
        DemoBracket b=new DemoBracket();
        check(!b.ready(2),"final locked");
        var first=b.participant(0,true);var second=b.participant(0,false);
        b.swap(0);check(b.participant(0,true).equals(second),"swap corners");
        b.finish(0,Outcome.BLUE_WIN,"1:2");b.finish(1,Outcome.RED_WIN,"4:0");
        check(b.ready(2)&&b.participant(2,true).equals(first),"promotion");
        b.swap(2);check(b.participant(2,false).equals(first),"final swap");
        b.finish(2,Outcome.RED_DISQUALIFIED,"2:1");check(b.result(2).winner().equals(first),"disqualification");
        b.clearResult(0);check(b.result(2)==null&&!b.ready(2),"replay invalidates final");
        b.finish(0,Outcome.RED_WIN,"3:1");check(b.ready(2),"replay promotes new winner");
        var p=new Participant("New","");b.edit(new Participant[]{p,first,second,new Participant("D","")});
        check(b.result(0)==null&&b.result(1)==null&&!b.ready(2)&&b.participant(0,true).equals(p),"edit clears dependent results");
        boolean rejected=false;try{b.finish(0,Outcome.DRAW,"2:2");}catch(IllegalArgumentException ex){rejected=true;}check(rejected,"no draw in bracket");
        System.out.println("DemoBracket self-test OK");
    }
}
