package ru.cus.server;

import java.util.*;

/** Pure draw and pre-competition resolution. No scoring or fictitious BYE attempts. */
public final class BracketEngine {
    private BracketEngine() {}
    public enum Format { OLYMPIC, ROUND }
    public enum Stage { MAIN, BRONZE, TIEBREAK }
    public enum Outcome { WINNER, LOSER }
    public enum State { WAITING, READY, BYE, IN_PROGRESS, COMPLETED, CANCELLED }
    public record Source(Integer position,Integer matchNumber,Outcome outcome) {
        static Source slot(int p) {return new Source(p,null,null);}
        static Source winner(int m) {return new Source(null,m,Outcome.WINNER);}
        static Source loser(int m) {return new Source(null,m,Outcome.LOSER);}
    }
    public record Pair(int number,Integer round,Stage stage,Source red,Source blue) {}
    public record Plan(Format format,boolean thirdPlaceMatch,List<UUID> slots,List<Pair> matches) {}
    public record Resolved(State status,UUID redEntryId,UUID blueEntryId,UUID byeWinnerEntryId) {}
    public static Format format(int n) {if(n<2 || n>1024) throw new IllegalArgumentException("Draw requires 2..1024 entries");return n==3||n==4?Format.ROUND:Format.OLYMPIC;}
    public static Plan draw(List<UUID> entries,boolean bronze,Random random) {
        Objects.requireNonNull(random);int n=entries.size();Format format=format(n);
        if(entries.stream().anyMatch(Objects::isNull)||new HashSet<>(entries).size()!=n) throw new IllegalArgumentException("Invalid entry set");
        var shuffled=new ArrayList<>(entries);Collections.shuffle(shuffled,random);
        if(format==Format.ROUND) {
            var pairs=new ArrayList<Pair>();var rotation=new ArrayList<>(shuffled);if(n%2!=0) rotation.add(null);
            int m=rotation.size();
            for(int r=1;r<m;r++) {
                for(int j=0;j<m/2;j++) {
                    UUID a=rotation.get(j),b=rotation.get(m-1-j);if(a==null||b==null) continue;
                    int x=shuffled.indexOf(a)+1,y=shuffled.indexOf(b)+1;
                    if((r+j)%2==0) {int z=x;x=y;y=z;}
                    pairs.add(new Pair(pairs.size()+1,r,Stage.MAIN,Source.slot(x),Source.slot(y)));
                }
                rotation.add(1,rotation.removeLast());
            }
            return new Plan(format,false,List.copyOf(shuffled),List.copyOf(pairs));
        }
        int size=2;while(size<n)size*=2;
        var slots=new ArrayList<UUID>(Collections.nCopies(size,null));
        var pairIndices=new ArrayList<Integer>();for(int i=0;i<size/2;i++)pairIndices.add(i);Collections.shuffle(pairIndices,random);
        // Randomly select distinct pairs for BYEs; each pair contains at least one athlete.
        Set<Integer> empty=new HashSet<>();for(int i=0;i<size-n;i++)empty.add(2*pairIndices.get(i)+random.nextInt(2));
        int j=0;for(int i=0;i<size;i++)if(!empty.contains(i))slots.set(i,shuffled.get(j++));
        var pairs=new ArrayList<Pair>();var prior=new ArrayList<Integer>();
        for(int i=1;i<=size;i+=2) {int k=pairs.size()+1;pairs.add(new Pair(k,1,Stage.MAIN,Source.slot(i),Source.slot(i+1)));prior.add(k);}
        int round=2;while(prior.size()>1) {
            var next=new ArrayList<Integer>();
            for(int i=0;i<prior.size();i+=2) {
                if(prior.size()==2 && bronze && size>=4) {
                    int k=pairs.size()+1;pairs.add(new Pair(k,null,Stage.BRONZE,Source.loser(prior.get(i)),Source.loser(prior.get(i+1))));
                }
                int k=pairs.size()+1;pairs.add(new Pair(k,round,Stage.MAIN,Source.winner(prior.get(i)),Source.winner(prior.get(i+1))));next.add(k);
            }
            prior=next;round++;
        }
        return new Plan(format,bronze&&size>=4,Collections.unmodifiableList(slots),List.copyOf(pairs));
    }
    /** Resolve only sources which are known before actual bouts. A null slot is a BYE, not a pending result. */
    public static Map<Integer,Resolved> resolve(List<UUID> slots,List<Pair> matches) {
        var result=new LinkedHashMap<Integer,Resolved>();
        for(Pair m:matches) {
            UUID r=entry(m.red,slots,result),b=entry(m.blue,slots,result);
            boolean redEmpty=m.red.position!=null&&r==null,blueEmpty=m.blue.position!=null&&b==null;
            if(redEmpty&&blueEmpty) throw new IllegalArgumentException("Two empty slots in one bout");
            State state=(redEmpty||blueEmpty)?State.BYE:r!=null&&b!=null?State.READY:State.WAITING;
            if(state==State.BYE&&r==null&&b==null) throw new IllegalArgumentException("Invalid BYE source");
            result.put(m.number,new Resolved(state,r,b,state==State.BYE?(r==null?b:r):null));
        }
        return result;
    }
    private static UUID entry(Source s,List<UUID> slots,Map<Integer,Resolved> result) {
        if(s.position!=null)return slots.get(s.position-1);
        var previous=Objects.requireNonNull(result.get(s.matchNumber),"Invalid match dependency");
        return s.outcome==Outcome.WINNER?previous.byeWinnerEntryId:null;
    }
    public static void validateSlots(List<UUID> old,List<UUID> next,List<Pair> pairs) {
        if(next==null||old.size()!=next.size()||!frequencies(old).equals(frequencies(next)))throw new IllegalArgumentException("Positions must contain exactly the original entries and BYEs");
        resolve(next,pairs);
    }
    private static Map<UUID,Integer> frequencies(List<UUID> list) {var m=new HashMap<UUID,Integer>();for(UUID id:list)m.merge(id,1,Integer::sum);return m;}
}
