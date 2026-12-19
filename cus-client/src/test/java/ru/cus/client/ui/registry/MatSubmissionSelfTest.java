package ru.cus.client.ui.registry;

import ru.cus.scoring.FightEngine.*;
import java.util.*;

public final class MatSubmissionSelfTest {
    public static void main(String[] args) {
        Participant r=new Participant("Red","Club A"),b=new Participant("Blue","Club B");
        Snapshot s=new Snapshot(r,b,Config.defaults(),Phase.ROUND,2,0,0,false,false,true,null,List.of(
            new JudgeScore(3,1),new JudgeScore(2,0),new JudgeScore(-1,-2),new JudgeScore(1,2)),3,1,0,0,0,0,List.of());
        var score=FightSubmission.submission(Outcome.RED_WIN,s,"");
        check(score.get("outcome").equals("RED_WIN")&&score.get("decisionType").equals("JUDGES"),"normal result");
        var judges=(List<?>)score.get("judges");check(judges.size()==4&&!((Map<?,?>)judges.get(2)).containsKey("redPoints"),"negative effective points not sent as invalid raw data");
        var dq=FightSubmission.submission(Outcome.RED_DISQUALIFIED,s,"Disqualification");
        check(dq.get("outcome").equals("BLUE_WIN")&&dq.get("redScore").equals(0)&&dq.get("blueScore").equals(4),"DQ mapping");
        try{FightSubmission.submission(Outcome.BLUE_WIN,s,"");throw new AssertionError("reason required");}catch(IllegalArgumentException expected){}
        var manual=FightSubmission.submission(Outcome.BLUE_WIN,s,"Chief decision");
        check(manual.get("decisionType").equals("MANUAL_DECISION")&&((List<?>)manual.get("judges")).isEmpty(),"manual decision");
        // A physical swap must retain the original server assignment for all result types.
        var physical=s.swapped();
        check(physical.red().equals(b)&&physical.redVotes()==s.blueVotes(),"physical swap");
        check(FightSubmission.submission(Outcome.BLUE_WIN.opposite(),physical.swapped(),"").equals(score),"swapped judges and winner");
        check(FightSubmission.submission(Outcome.BLUE_DISQUALIFIED.opposite(),physical.swapped(),"Disqualification").equals(dq),"swapped DQ");
        check(FightSubmission.submission(Outcome.RED_WIN.opposite(),physical.swapped(),"Chief decision").equals(manual),"swapped manual decision");
        for(int red=0;red<=5;red++){
            var total=FightSubmission.tulSubmission(red,5-red);
            check(total.get("redScore").equals(red)&&total.get("blueScore").equals(5-red)
                &&total.get("outcome").equals(red>=3?"RED_WIN":"BLUE_WIN")
                &&((List<?>)total.get("judges")).isEmpty(),"aggregate score "+red);
        }
        try{FightSubmission.tulSubmission(2,2);throw new AssertionError("five votes required");}catch(IllegalArgumentException expected){}
        try{FightSubmission.tulSubmission(-1,6);throw new AssertionError("invalid totals");}catch(IllegalArgumentException expected){}
        System.out.println("MatSubmissionSelfTest passed");
    }
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
