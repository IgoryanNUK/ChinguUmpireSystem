package ru.cus.client.ui.registry;

import java.util.*;
import ru.cus.scoring.FightEngine.*;

/** Protocol mapping, independent of the JavaFX toolkit. */
final class FightSubmission {
    private FightSubmission(){}
    static Map<String,Object> submission(Outcome chosen,Snapshot snapshot,String reason){
        int red=snapshot.redVotes(),blue=snapshot.blueVotes();
        String outcome=switch(chosen){case RED_WIN,BLUE_DISQUALIFIED->"RED_WIN";case BLUE_WIN,RED_DISQUALIFIED->"BLUE_WIN";case DRAW->"DRAW";};
        String voted=red>blue?"RED_WIN":blue>red?"BLUE_WIN":"DRAW";
        String decision="JUDGES";List<Map<String,Object>> judges=new ArrayList<>();
        if(chosen==Outcome.RED_DISQUALIFIED||chosen==Outcome.BLUE_DISQUALIFIED){decision="DISQUALIFICATION";red=outcome.equals("RED_WIN")?4:0;blue=4-red;}
        else if(!voted.equals(outcome)){decision="MANUAL_DECISION";}
        else for(int i=0;i<snapshot.judges().size();i++){
            var j=snapshot.judges().get(i);Map<String,Object> judge=new LinkedHashMap<>();
            judge.put("judgeNumber",i+1);judge.put("vote",j.red()>j.blue()?"RED":j.red()<j.blue()?"BLUE":"DRAW");
            // API permits votes without raw points, but it does not permit negative effective scores.
            if(j.red()>=0&&j.blue()>=0){judge.put("redPoints",j.red());judge.put("bluePoints",j.blue());}judges.add(judge);
        }
        if(!decision.equals("JUDGES")&&(reason==null||reason.isBlank()))throw new IllegalArgumentException("Укажите причину решения.");
        Map<String,Object> body=new LinkedHashMap<>();body.put("outcome",outcome);body.put("redScore",red);body.put("blueScore",blue);body.put("decisionType",decision);body.put("fought",true);body.put("comment",reason==null||reason.isBlank()?null:reason);body.put("judges",judges);return body;
    }
    static Map<String,Object> tulSubmission(List<String> votes){
        if(votes==null||votes.size()!=5||votes.stream().anyMatch(v->!"RED".equals(v)&&!"BLUE".equals(v)))throw new IllegalArgumentException("Нужно выставить пять флажков.");
        List<Map<String,Object>> judges=new ArrayList<>();int red=0;
        for(int i=0;i<5;i++){String v=votes.get(i);if(v.equals("RED"))red++;judges.add(Map.of("judgeNumber",i+1,"vote",v));}
        return Map.of("outcome",red>=3?"RED_WIN":"BLUE_WIN","redScore",red,"blueScore",5-red,"decisionType","JUDGES","fought",true,"judges",judges);
    }
}
