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
    public record Affinity(UUID club,UUID coach) {}
    public static Format format(int n) {if(n<2 || n>1024) throw new IllegalArgumentException("Draw requires 2..1024 entries");return n==3||n==4?Format.ROUND:Format.OLYMPIC;}
    public static Plan draw(List<UUID> entries,boolean bronze,Random random) {return draw(entries,bronze,random,Map.of());}
    public static Plan draw(List<UUID> entries,boolean bronze,Random random,Map<UUID,Affinity> affiliations) {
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
        if(!affiliations.isEmpty())spread(slots,shuffled,affiliations,random);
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
    /** Greedy placement followed by improving random swaps. Compare conflicts in earliest
     * rounds first, all club conflicts before any coach conflicts. BYEs stay in distinct pairs. */
    private static void spread(List<UUID> slots,List<UUID> shuffled,Map<UUID,Affinity> affinities,Random random){
        int n=slots.size(),levels=Integer.numberOfTrailingZeros(n);
        var occupied=new ArrayList<Integer>();for(int i=0;i<n;i++)if(slots.get(i)!=null)occupied.add(i);
        var clubs=new HashMap<UUID,Integer>();var coaches=new HashMap<UUID,Integer>();
        for(UUID e:shuffled){Affinity a=affinities.get(e);if(a!=null){if(a.club()!=null)clubs.merge(a.club(),1,Integer::sum);if(a.coach()!=null)coaches.merge(a.coach(),1,Integer::sum);}}
        var order=new ArrayList<>(shuffled);order.sort(Comparator.<UUID>comparingInt(e->{Affinity a=affinities.get(e);return a==null?0:clubs.getOrDefault(a.club(),0);}).reversed().thenComparing(Comparator.<UUID>comparingInt(e->{Affinity a=affinities.get(e);return a==null?0:coaches.getOrDefault(a.coach(),0);}).reversed()));
        record Block(UUID group,int level,int index){}
        var cc=new HashMap<Block,Integer>();var tc=new HashMap<Block,Integer>();
        Collections.fill(slots,null);
        var free=new ArrayList<>(occupied);Collections.shuffle(free,random);
        for(UUID e:order){
            Affinity a=affinities.getOrDefault(e,new Affinity(null,null));int best=-1;int[] bestCost=null;
            for(int pos:free){int[] cost=new int[2*levels];
                for(int l=1;l<=levels;l++){
                    if(a.club()!=null)cost[l-1]=cc.getOrDefault(new Block(a.club(),l,pos>>l),0);
                    if(a.coach()!=null)cost[levels+l-1]=tc.getOrDefault(new Block(a.coach(),l,pos>>l),0);
                }
                if(bestCost==null||compare(cost,bestCost)<0){best=pos;bestCost=cost;}
            }
            slots.set(best,e);free.remove(Integer.valueOf(best));
            for(int l=1;l<=levels;l++){if(a.club()!=null)cc.merge(new Block(a.club(),l,best>>l),1,Integer::sum);if(a.coach()!=null)tc.merge(new Block(a.coach(),l,best>>l),1,Integer::sum);}
        }
        // Compare exact earliest-round pair conflicts before/after a swap; all unaffected
        // pairs cancel. This never worsens the allocation, and keeps random ties random.
        for(int iter=0;iter<Math.min(4096,occupied.size()*24);iter++){
            int i=occupied.get(random.nextInt(occupied.size())),j=occupied.get(random.nextInt(occupied.size()));if(i==j)continue;
            Affinity a=affinities.get(slots.get(i)),b=affinities.get(slots.get(j));if(Objects.equals(a,b))continue;
            int[] delta=new int[levels*2];
            for(int k:occupied){if(k==i||k==j)continue;Affinity c=affinities.get(slots.get(k));
                int li=31-Integer.numberOfLeadingZeros(i^k),lj=31-Integer.numberOfLeadingZeros(j^k);
                if(li==lj)continue;
                conflict(delta,a,c,li,levels,-1);conflict(delta,a,c,lj,levels,1);
                conflict(delta,b,c,lj,levels,-1);conflict(delta,b,c,li,levels,1);
            }
            if(compare(delta,new int[levels*2])<0)Collections.swap(slots,i,j);
        }
    }
    private static int compare(int[] a,int[] b){for(int i=0;i<a.length;i++){int c=Integer.compare(a[i],b[i]);if(c!=0)return c;}return 0;}
    private static void conflict(int[] delta,Affinity a,Affinity b,int round,int levels,int amount){
        if(a==null||b==null)return;
        if(a.club()!=null&&a.club().equals(b.club()))delta[round]+=amount;
        if(a.coach()!=null&&a.coach().equals(b.coach()))delta[levels+round]+=amount;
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
