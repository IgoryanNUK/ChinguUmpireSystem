package ru.cus.server;

import java.util.*;
import static ru.cus.server.BracketEngine.*;

/** Resolution and scoring without database or UI dependencies. */
public final class MatchEngine {
    private MatchEngine() {}
    public enum Result { RED_WIN, BLUE_WIN, DRAW }
    public enum Decision { JUDGES, NO_SHOW, DISQUALIFICATION, WITHDRAWAL, MANUAL_DECISION, EXTRA_ROUND, FIRST_HIT }
    public record Score(Result outcome,Integer redScore,Integer blueScore,Decision decisionType,boolean fought,String comment) {}
    public record Accepted(UUID red,UUID blue,Score score) {}
    public record Standing(UUID entryId,int points,int votes,int bouts,int place,boolean tied) {}
    public static Score validate(Format format,Stage stage,Score s) {return validate(format,stage,s,4);}
    public static Score validate(Format format,Stage stage,Score s,int judgeCount) {
        if(s==null||s.outcome==null||s.decisionType==null)throw new IllegalArgumentException("Outcome and decisionType required");
        if(s.outcome==Result.DRAW&&(format==Format.OLYMPIC||judgeCount==5))throw new IllegalArgumentException("Olympic match requires a winner");
        if(!s.fought) {
            if(!Set.of(Decision.NO_SHOW,Decision.WITHDRAWAL,Decision.DISQUALIFICATION).contains(s.decisionType)||s.outcome==Result.DRAW||s.redScore!=null||s.blueScore!=null)throw new IllegalArgumentException("Unfought bout requires technical winner and no votes");
        } else {
            if(s.decisionType==Decision.NO_SHOW)throw new IllegalArgumentException("No-show cannot be fought");
            if(s.redScore==null||s.blueScore==null||s.redScore<0||s.blueScore<0||s.redScore>judgeCount||s.blueScore>judgeCount||s.redScore+s.blueScore>judgeCount)throw new IllegalArgumentException("Provide valid judge votes for discipline");
            Result votes=s.redScore>s.blueScore?Result.RED_WIN:s.redScore<s.blueScore?Result.BLUE_WIN:Result.DRAW;
            if(judgeCount==5&&s.decisionType==Decision.JUDGES&&(s.redScore+s.blueScore!=5||s.outcome==Result.DRAW))throw new IllegalArgumentException("Tul requires five flags and a winner");
            if(s.decisionType==Decision.JUDGES&&votes!=s.outcome)throw new IllegalArgumentException("Outcome does not match judge votes");
            if(s.decisionType==Decision.DISQUALIFICATION&&(s.outcome==Result.DRAW||(s.outcome==Result.RED_WIN?(s.redScore!=judgeCount||s.blueScore!=0):(s.redScore!=0||s.blueScore!=judgeCount))))throw new IllegalArgumentException("Disqualification during bout requires all votes for winner");
            if(Set.of(Decision.EXTRA_ROUND,Decision.FIRST_HIT).contains(s.decisionType)&&(format!=Format.OLYMPIC||s.outcome==Result.DRAW))throw new IllegalArgumentException("Extra round/first hit requires Olympic winner");
        }
        if(s.decisionType!=Decision.JUDGES&&(s.comment==null||s.comment.isBlank()))throw new IllegalArgumentException("Technical decision requires comment");
        return s;
    }
    public static UUID winner(Accepted a){return switch(a.score.outcome){case RED_WIN->a.red;case BLUE_WIN->a.blue;case DRAW->null;};}
    public static UUID loser(Accepted a){return switch(a.score.outcome){case RED_WIN->a.blue;case BLUE_WIN->a.red;case DRAW->null;};}
    public static Map<Integer,Resolved> resolve(List<UUID> slots,List<Pair> pairs,Map<Integer,Accepted> accepted,Set<Integer> running) {
        var out=new LinkedHashMap<Integer,Resolved>();
        for(Pair m:pairs){
            UUID r=entry(m.red(),slots,out,accepted),b=entry(m.blue(),slots,out,accepted);
            boolean bye=(m.red().position()!=null&&r==null)||(m.blue().position()!=null&&b==null);
            Accepted a=accepted.get(m.number());
            if(a!=null&&(!Objects.equals(r,a.red)||!Objects.equals(b,a.blue)))throw new IllegalStateException("Accepted attempt participants differ from resolved match "+m.number());
            State state=a!=null?State.COMPLETED:running.contains(m.number())?State.IN_PROGRESS:bye?State.BYE:r!=null&&b!=null?State.READY:State.WAITING;
            out.put(m.number(),new Resolved(state,r,b,bye?(r==null?b:r):null));
        }
        return out;
    }
    private static UUID entry(Source s,List<UUID> slots,Map<Integer,Resolved> resolved,Map<Integer,Accepted> accepted){
        if(s.position()!=null)return slots.get(s.position()-1);
        var a=accepted.get(s.matchNumber());if(a!=null)return s.outcome()==Outcome.WINNER?winner(a):loser(a);
        return s.outcome()==Outcome.WINNER?resolved.get(s.matchNumber()).byeWinnerEntryId():null;
    }
    public static Set<Integer> affected(List<Pair> pairs,int root){var ids=new LinkedHashSet<Integer>();ids.add(root);for(Pair p:pairs)if(ids.contains(p.red().matchNumber())||ids.contains(p.blue().matchNumber()))ids.add(p.number());return ids;}
    public static List<Standing> standings(Collection<UUID> entries,Collection<Accepted> accepted){
        Map<UUID,int[]> totals=new HashMap<>();for(UUID e:entries)totals.put(e,new int[3]);
        for(Accepted a:accepted){if(!a.score.fought)continue;int[] r=totals.get(a.red),b=totals.get(a.blue);r[0]+=a.score.outcome==Result.RED_WIN?2:a.score.outcome==Result.DRAW?1:0;b[0]+=a.score.outcome==Result.BLUE_WIN?2:a.score.outcome==Result.DRAW?1:0;r[1]+=a.score.redScore;b[1]+=a.score.blueScore;r[2]++;b[2]++;}
        var sorted=new ArrayList<>(totals.keySet());sorted.sort(Comparator.<UUID>comparingInt(e->totals.get(e)[0]).reversed().thenComparing(Comparator.<UUID>comparingInt(e->totals.get(e)[1]).reversed()).thenComparing(UUID::toString));
        var out=new ArrayList<Standing>();int place=0;for(int i=0;i<sorted.size();i++){UUID id=sorted.get(i);int[] x=totals.get(id);boolean prev=i>0&&equal(x,totals.get(sorted.get(i-1)));boolean next=i+1<sorted.size()&&equal(x,totals.get(sorted.get(i+1)));if(!prev)place=i+1;out.add(new Standing(id,x[0],x[1],x[2],place,prev||next));}return out;
    }
    private static boolean equal(int[] a,int[] b){return a[0]==b[0]&&a[1]==b[1];}
}
