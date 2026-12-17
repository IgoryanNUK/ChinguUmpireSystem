package ru.cus.client.ui.registry;

import ru.cus.scoring.FightEngine.*;
import java.util.*;

public final class MatSubmissionSelfTest {
    public static void main(String[] args) {
        Participant r=new Participant("Red","Club A"),b=new Participant("Blue","Club B");
        Snapshot s=new Snapshot(r,b,Config.defaults(),Phase.ROUND,2,0,0,false,false,true,null,List.of(
            new JudgeScore(3,1),new JudgeScore(2,0),new JudgeScore(-1,-2),new JudgeScore(1,2)),3,1,0,0,0,0,List.of());
        var score=MatWorkspace.submission(Outcome.RED_WIN,s,"");
        check(score.get("outcome").equals("RED_WIN")&&score.get("decisionType").equals("JUDGES"),"normal result");
        var judges=(List<?>)score.get("judges");check(judges.size()==4&&!((Map<?,?>)judges.get(2)).containsKey("redPoints"),"negative effective points not sent as invalid raw data");
        var dq=MatWorkspace.submission(Outcome.RED_DISQUALIFIED,s,"Disqualification");
        check(dq.get("outcome").equals("BLUE_WIN")&&dq.get("redScore").equals(0)&&dq.get("blueScore").equals(4),"DQ mapping");
        try{MatWorkspace.submission(Outcome.BLUE_WIN,s,"");throw new AssertionError("reason required");}catch(IllegalArgumentException expected){}
        var manual=MatWorkspace.submission(Outcome.BLUE_WIN,s,"Chief decision");
        check(manual.get("decisionType").equals("MANUAL_DECISION")&&((List<?>)manual.get("judges")).isEmpty(),"manual decision");
        System.out.println("MatSubmissionSelfTest passed");
    }
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
