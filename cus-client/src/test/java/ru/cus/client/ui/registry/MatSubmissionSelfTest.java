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
        var flags=FightSubmission.tulSubmission(List.of("RED","RED","BLUE","RED","RED"));
        check(flags.get("redScore").equals(4)&&flags.get("blueScore").equals(1)&&((List<?>)flags.get("judges")).size()==5,"five tul flags");
        try{FightSubmission.tulSubmission(List.of("RED","BLUE"));throw new AssertionError("five flags required");}catch(IllegalArgumentException expected){}
        System.out.println("MatSubmissionSelfTest passed");
    }
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
