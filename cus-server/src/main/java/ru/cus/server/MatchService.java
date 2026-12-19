package ru.cus.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.http.HttpStatus;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import static ru.cus.server.BracketEngine.*;
import static ru.cus.server.MatchEngine.*;

@Service
public class MatchService {
    private final BracketService brackets;private final ObjectMapper json;
    MatchService(BracketService brackets,ObjectMapper json){this.brackets=brackets;this.json=json;}
    public enum Detail { BASIC, DETAILED, DEBUG }
    public record ResultSettings(Detail resultDetail) {}
    public ResultSettings settings(JdbcTemplate db){var v=db.query("SELECT value #>> '{}' FROM tournament_settings WHERE key='result_detail'",(r,i)->r.getString(1));return new ResultSettings(v.isEmpty()?Detail.BASIC:Detail.valueOf(v.getFirst()));}
    public ResultSettings settings(JdbcTemplate db,ResultSettings body){if(body==null||body.resultDetail==null)throw ApiException.bad("resultDetail required");db.update("INSERT INTO tournament_settings(key,value) VALUES ('result_detail',to_jsonb(?::text)) ON CONFLICT(key) DO UPDATE SET value=excluded.value",body.resultDetail.name());return settings(db);}
    public record StartInput(UUID redEntryId,UUID blueEntryId,JsonNode parameters) {}
    public enum Vote { RED, BLUE, DRAW }
    public record Judge(int judgeNumber,Integer redPoints,Integer bluePoints,Vote vote) {}
    public record FinishInput(Result outcome,Integer redScore,Integer blueScore,Decision decisionType,Boolean fought,String comment,List<Judge> judges) {}
    public record Attempt(UUID id,UUID matchId,int attemptNumber,UUID redEntryId,UUID blueEntryId,JsonNode parameters,OffsetDateTime startedAt,OffsetDateTime finishedAt,String status,Score result,boolean accepted,List<Judge> judges,OffsetDateTime invalidatedAt,String invalidationReason,UUID correctedFromAttemptId) {}
    public record Impact(UUID matchId,int number,UUID acceptedAttemptId,boolean retire) {}
    public record ResetPreview(List<Impact> affected,boolean runningBlocked) {}
    public record ResetInput(List<UUID> acceptedAttemptIds,List<UUID> retireMatchIds,String reason) {}
    public record CorrectInput(ResetInput confirmation,FinishInput result) {}
    public record Place(UUID entryId,int place) {}
    public record Summary(BracketService.Status status,boolean mainComplete,List<Standing> standings,List<Place> places,List<List<UUID>> unresolvedTies) {}
    private static <T> T tx(JdbcTemplate db,Supplier<T> op){return new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource()))).execute(s->op.get());}
    private static <T> T one(List<T> rows,String name){if(rows.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,name+" not found");return rows.getFirst();}
    private JsonNode parse(String v){try{return json.readTree(v);}catch(java.io.IOException e){throw new IllegalStateException(e);}}
    private static Score score(java.sql.ResultSet r,int start)throws java.sql.SQLException {String outcome=r.getString(start);return outcome==null?null:new Score(Result.valueOf(outcome),r.getObject(start+1,Integer.class),r.getObject(start+2,Integer.class),Decision.valueOf(r.getString(start+3)),r.getBoolean(start+4),r.getString(start+5));}
    static Map<Integer,Accepted> accepted(JdbcTemplate db,UUID bracketId){
        var out=new HashMap<Integer,Accepted>();db.query("""
            SELECT m.number,a.red_entry_id,a.blue_entry_id,r.outcome::text,r.red_score,r.blue_score,r.decision_type::text,r.fought,r.comment
            FROM matches m JOIN match_attempts a ON a.id=m.accepted_attempt_id JOIN match_results r ON r.attempt_id=a.id WHERE m.bracket_id=?
            """,(r,i)->{out.put(r.getInt(1),new Accepted(r.getObject(2,UUID.class),r.getObject(3,UUID.class),score(r,4)));return r.getInt(1);},bracketId);return out;
    }
    private BracketService.Header editable(JdbcTemplate db,UUID id){var h=brackets.header(db,id);if(h.status()==BracketService.Status.CANCELLED||h.status()==BracketService.Status.SUBMITTED)throw ApiException.conflict("Bracket is closed");return h;}
    private BracketService.RawMatch match(JdbcTemplate db,UUID bracket,UUID id){return one(brackets.rawMatches(db,bracket).stream().filter(m->m.id().equals(id)).toList(),"Match");}
    private static Map<Integer,Resolved> resolved(List<BracketService.RawSlot> slots,List<BracketService.RawMatch> matches,Map<Integer,Accepted> a){return MatchEngine.resolve(slots.stream().map(BracketService.RawSlot::entryId).toList(),matches.stream().map(BracketService.RawMatch::pair).toList(),a,matches.stream().filter(m->m.status()==State.IN_PROGRESS).map(m->m.pair().number()).collect(java.util.stream.Collectors.toSet()));}
    private List<Judge> judges(JdbcTemplate db,UUID attempt){return db.query("SELECT judge_number,red_points,blue_points,vote::text FROM judge_results WHERE attempt_id=? ORDER BY judge_number",(r,i)->new Judge(r.getInt(1),r.getObject(2,Integer.class),r.getObject(3,Integer.class),Vote.valueOf(r.getString(4))),attempt);}
    public List<Attempt> history(JdbcTemplate db,UUID bracket,UUID matchId){match(db,bracket,matchId);return db.query("""
        SELECT a.id,a.match_id,a.attempt_number,a.red_entry_id,a.blue_entry_id,a.parameters::text,a.started_at,a.finished_at,a.status::text,
          r.outcome::text,r.red_score,r.blue_score,r.decision_type::text,r.fought,r.comment,COALESCE(m.accepted_attempt_id=a.id,false),i.invalidated_at,i.reason,a.corrected_from_attempt_id
        FROM match_attempts a JOIN matches m ON m.id=a.match_id LEFT JOIN match_results r ON r.attempt_id=a.id LEFT JOIN result_invalidations i ON i.attempt_id=a.id WHERE a.match_id=? ORDER BY a.attempt_number
        """,(r,i)->new Attempt(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getInt(3),r.getObject(4,UUID.class),r.getObject(5,UUID.class),parse(r.getString(6)),r.getObject(7,OffsetDateTime.class),r.getObject(8,OffsetDateTime.class),r.getString(9),score(r,10),r.getBoolean(16),List.of(),r.getObject(17,OffsetDateTime.class),r.getString(18),r.getObject(19,UUID.class)),matchId).stream().map(a->new Attempt(a.id,a.matchId,a.attemptNumber,a.redEntryId,a.blueEntryId,a.parameters,a.startedAt,a.finishedAt,a.status,a.result,a.accepted,judges(db,a.id),a.invalidatedAt,a.invalidationReason,a.correctedFromAttemptId)).toList();}
    private Attempt attempt(JdbcTemplate db,UUID bracket,UUID matchId,UUID id){return one(history(db,bracket,matchId).stream().filter(a->a.id.equals(id)).toList(),"Attempt");}
    public Attempt start(JdbcTemplate db,LocalDate date,UUID bracket,UUID matchId,StartInput body){return tx(db,()->{
        var h=editable(db,bracket);var m=match(db,bracket,matchId);if(h.status()==BracketService.Status.READY&&!h.currentRevision())throw ApiException.conflict("Category revision changed before start");
        MatService.requireMatAvailable(db,h.matId(),bracket);
        if(m.status()!=State.READY)throw ApiException.conflict("Match is not READY");var all=brackets.rawMatches(db,bracket);if(all.stream().anyMatch(x->x.status()==State.IN_PROGRESS))throw ApiException.conflict("Another match is running in this bracket");
        var r=resolved(brackets.rawSlots(db,bracket),all,accepted(db,bracket)).get(m.pair().number());if(body==null||!Objects.equals(body.redEntryId,r.redEntryId())||!Objects.equals(body.blueEntryId,r.blueEntryId())||r.redEntryId()==null||r.blueEntryId()==null)throw ApiException.conflict("Participants changed; refresh bracket");
        JsonNode p=body.parameters;if(p==null){p=brackets.get(db,date,bracket).categoryParameters().get("boutParameters");if(p==null||p.isNull())p=parse("{}");}if(!p.isObject())throw ApiException.bad("parameters must be an object");
        UUID id=UUID.randomUUID();db.update("INSERT INTO match_attempts(id,match_id,attempt_number,red_entry_id,blue_entry_id,parameters) SELECT ?,?,COALESCE(max(attempt_number),0)+1,?,?,?::jsonb FROM match_attempts WHERE match_id=?",id,matchId,r.redEntryId(),r.blueEntryId(),p.toString(),matchId);
        db.update("UPDATE matches SET status='IN_PROGRESS' WHERE id=?",matchId);db.update("UPDATE brackets SET status='IN_PROGRESS' WHERE id=?",bracket);db.update("UPDATE mats SET next_match_id=NULL WHERE next_match_id=?",matchId);return attempt(db,bracket,matchId,id);
    });}
    static int judgeCount(JdbcTemplate db,BracketService.Header h){return "TUL".equals(db.queryForObject("SELECT code FROM disciplines WHERE id=?",String.class,h.disciplineId()))?5:4;}
    private BracketService.Header editableResult(JdbcTemplate db,UUID id){var h=brackets.header(db,id);if(h.status()==BracketService.Status.CANCELLED)throw ApiException.conflict("Bracket is closed");return h;}
    static void validateJudges(Score s,List<Judge> js,int count){if(js==null||js.isEmpty())return;if(!s.fought()||s.decisionType()!=Decision.JUDGES||js.size()!=count)throw ApiException.bad("Individual judges must match discipline");var seen=new HashSet<Integer>();int red=0,blue=0;for(var j:js){if(j==null||j.judgeNumber<1||j.judgeNumber>count||!seen.add(j.judgeNumber)||j.vote==null||(count==5&&j.vote==Vote.DRAW)||(j.redPoints==null)!=(j.bluePoints==null))throw ApiException.bad("Invalid judge data");if(j.redPoints!=null&&(j.redPoints<0||j.bluePoints<0||j.vote!=(j.redPoints>j.bluePoints?Vote.RED:j.redPoints<j.bluePoints?Vote.BLUE:Vote.DRAW)))throw ApiException.bad("Judge vote does not match points");if(j.vote==Vote.RED)red++;if(j.vote==Vote.BLUE)blue++;}if(red!=s.redScore()||blue!=s.blueScore())throw ApiException.bad("Individual votes do not match result");}
    public Attempt finish(JdbcTemplate db,UUID bracket,UUID matchId,UUID id,FinishInput body){return tx(db,()->{
        var h=editable(db,bracket);var m=match(db,bracket,matchId);var a=attempt(db,bracket,matchId,id);if(!a.status.equals("IN_PROGRESS")||m.status()!=State.IN_PROGRESS)throw ApiException.conflict("Attempt is not running");if(body==null||body.fought==null)throw ApiException.bad("fought is required");
        int count=judgeCount(db,h);Score s;try{s=MatchEngine.validate(h.format(),m.pair().stage(),new Score(body.outcome,body.redScore,body.blueScore,body.decisionType,body.fought,body.comment),count);}catch(IllegalArgumentException ex){throw ApiException.bad(ex.getMessage());}validateJudges(s,body.judges,count);
        db.update("INSERT INTO match_results(attempt_id,outcome,red_score,blue_score,decision_type,fought,comment) VALUES (?,?::result_outcome,?,?,?::decision_type,?,?)",id,s.outcome().name(),s.redScore(),s.blueScore(),s.decisionType().name(),s.fought(),s.comment());
        if((count==5||settings(db).resultDetail()!=Detail.BASIC)&&body.judges!=null)for(var j:body.judges)db.update("INSERT INTO judge_results(attempt_id,judge_number,red_points,blue_points,vote) VALUES (?,?,?,?,?::judge_vote)",id,j.judgeNumber,j.redPoints,j.bluePoints,j.vote.name());
        db.update("UPDATE match_attempts SET status='FINISHED',finished_at=now() WHERE id=?",id);db.update("UPDATE matches SET status='COMPLETED',accepted_attempt_id=? WHERE id=?",id,matchId);sync(db,bracket);return attempt(db,bracket,matchId,id);
    });}
    public Attempt cancel(JdbcTemplate db,UUID bracket,UUID matchId,UUID id){return tx(db,()->{editable(db,bracket);var a=attempt(db,bracket,matchId,id);if(!a.status.equals("IN_PROGRESS"))throw ApiException.conflict("Only running attempts can be cancelled");db.update("UPDATE match_attempts SET status='CANCELLED',finished_at=now() WHERE id=?",id);db.update("UPDATE matches SET status='READY' WHERE id=?",matchId);sync(db,bracket);return attempt(db,bracket,matchId,id);});}
    public record RecoveryInput(UUID expectedAttemptId) {}
    /** Authorized organizer recovery. Does not require a live mat session.
     * The expected attempt protects a newly started fight against stale UI actions. */
    public BracketService.View recover(JdbcTemplate db,LocalDate date,UUID bracket,UUID matchId,RecoveryInput body){return tx(db,()->{
        var h=editable(db,bracket);var m=match(db,bracket,matchId);
        if(m.status()!=State.IN_PROGRESS||body==null)throw ApiException.conflict("Running match changed; refresh");
        var running=db.query("SELECT id FROM match_attempts WHERE match_id=? AND status='IN_PROGRESS'",(r,i)->r.getObject(1,UUID.class),matchId);
        UUID actual=running.isEmpty()?null:running.getFirst();
        if(running.size()>1||!Objects.equals(actual,body.expectedAttemptId()))throw ApiException.conflict("Running match changed; refresh");
        if(actual!=null){
            if(Objects.equals(actual,m.attemptId()))throw ApiException.conflict("Accepted result must not be cancelled");
            db.update("UPDATE match_attempts SET status='CANCELLED',finished_at=now() WHERE id=? AND status='IN_PROGRESS'",actual);
        }
        // Also repairs an orphan IN_PROGRESS flag with no running attempt.
        // sync derives READY/WAITING/COMPLETED from the graph and accepted results.
        db.update("UPDATE matches SET status='READY' WHERE id=? AND status='IN_PROGRESS'",matchId);
        sync(db,bracket);
        if(h.matId()!=null){
            db.update("""
                UPDATE mats SET controller_session_id=NULL WHERE id=?
                AND controller_session_id IN (SELECT s.id FROM access_sessions s LEFT JOIN access_grants g ON g.id=s.grant_id WHERE s.grant_id IS NULL OR g.role='CHIEF_JUDGE')
                AND NOT EXISTS (SELECT 1 FROM brackets b JOIN matches f ON f.bracket_id=b.id WHERE b.mat_id=? AND f.status='IN_PROGRESS')
                """,h.matId(),h.matId());
        }
        return brackets.get(db,date,bracket);
    });}
    private static boolean done(BracketService.RawMatch m){return m.status()==State.COMPLETED||m.status()==State.BYE;}
    record Group(List<UUID> entries) {}
    private static List<Group> groups(List<Standing> rows){var out=new ArrayList<Group>();for(int i=0;i<rows.size();){int j=i+1;while(j<rows.size()&&rows.get(j).place()==rows.get(i).place())j++;out.add(new Group(rows.subList(i,j).stream().map(Standing::entryId).toList()));i=j;}return out;}
    static List<Group> rankedGroups(List<Standing> base,List<BracketService.RawMatch> ms,Map<Integer,Accepted> a){var gs=groups(base);var rounds=ms.stream().filter(m->m.pair().stage()==Stage.TIEBREAK&&m.status()!=State.CANCELLED).map(m->m.pair().round()).distinct().sorted().toList();for(int round:rounds){var rm=ms.stream().filter(m->m.pair().stage()==Stage.TIEBREAK&&Objects.equals(m.pair().round(),round)&&m.status()!=State.CANCELLED).toList();if(rm.stream().anyMatch(m->!done(m)))break;var next=new ArrayList<Group>();for(var g:gs){var local=rm.stream().map(m->a.get(m.pair().number())).filter(Objects::nonNull).filter(x->g.entries.contains(x.red())&&g.entries.contains(x.blue())).toList();if(local.isEmpty())next.add(g);else next.addAll(groups(MatchEngine.standings(g.entries,local)));}gs=next;}return gs;}
    public Summary summary(JdbcTemplate db,UUID bracket){var h=brackets.header(db,bracket);var ms=brackets.rawMatches(db,bracket);var a=accepted(db,bracket);var entries=brackets.rawSlots(db,bracket).stream().map(BracketService.RawSlot::entryId).filter(Objects::nonNull).toList();boolean main=ms.stream().filter(m->m.pair().stage()!=Stage.TIEBREAK).allMatch(MatchService::done);var places=new ArrayList<Place>();var ties=new ArrayList<List<UUID>>();List<Standing> standings=List.of();
        if(h.format()==Format.ROUND){standings=MatchEngine.standings(entries,ms.stream().filter(m->m.pair().stage()==Stage.MAIN).map(m->a.get(m.pair().number())).filter(Objects::nonNull).toList());if(main){var groups=rankedGroups(standings,ms,a);int p=1;for(var g:groups){if(g.entries.size()>1)ties.add(g.entries);else places.add(new Place(g.entries.getFirst(),p));p+=g.entries.size();}}}
        else if(main){var finalMatch=ms.stream().filter(m->m.pair().stage()==Stage.MAIN).max(Comparator.comparingInt(m->m.pair().round())).orElseThrow();var f=a.get(finalMatch.pair().number());if(f!=null){places.add(new Place(winner(f),1));places.add(new Place(loser(f),2));var bronze=ms.stream().filter(m->m.pair().stage()==Stage.BRONZE).findFirst();if(bronze.isPresent()){var b=a.get(bronze.get().pair().number());if(b!=null){places.add(new Place(winner(b),3));places.add(new Place(loser(b),4));}}else if(finalMatch.pair().round()>1){for(var m:ms)if(m.pair().stage()==Stage.MAIN&&Objects.equals(m.pair().round(),finalMatch.pair().round()-1)){var x=a.get(m.pair().number());if(x!=null)places.add(new Place(loser(x),3));}}}}
        return new Summary(h.status(),main,standings,places,ties);
    }
    private void sync(JdbcTemplate db,UUID bracket){var ms=brackets.rawMatches(db,bracket);var states=resolved(brackets.rawSlots(db,bracket),ms,accepted(db,bracket));for(var m:ms)if(m.status()!=State.CANCELLED)db.update("UPDATE matches SET status=?::match_status WHERE id=?",states.get(m.pair().number()).status().name(),m.id());var s=summary(db,bracket);boolean finished=s.mainComplete&&s.unresolvedTies.isEmpty()&&brackets.rawMatches(db,bracket).stream().filter(m->m.status()!=State.CANCELLED).allMatch(MatchService::done);db.update("UPDATE brackets SET status=?::bracket_status WHERE id=?",finished?"COMPLETED":"IN_PROGRESS",bracket);}
    public BracketService.View tiebreak(JdbcTemplate db,LocalDate date,UUID bracket){return tx(db,()->{var h=editable(db,bracket);if(h.format()!=Format.ROUND)throw ApiException.bad("Tiebreak is for ROUND");var s=summary(db,bracket);var ms=brackets.rawMatches(db,bracket);if(!s.mainComplete||s.unresolvedTies.isEmpty()||ms.stream().anyMatch(m->m.status()!=State.CANCELLED&&!done(m)))throw ApiException.conflict("Finish all existing bouts and require unresolved ties");int round=ms.stream().filter(m->m.pair().stage()==Stage.TIEBREAK).mapToInt(m->m.pair().round()).max().orElse(0)+1;int number=ms.stream().mapToInt(m->m.pair().number()).max().orElse(0),order=ms.stream().mapToInt(BracketService.RawMatch::executionOrder).max().orElse(0);var slots=new HashMap<UUID,UUID>();for(var slot:brackets.rawSlots(db,bracket))slots.put(slot.entryId(),slot.id());for(var group:s.unresolvedTies)for(int i=0;i<group.size();i++)for(int j=i+1;j<group.size();j++)db.update("INSERT INTO matches(id,bracket_id,number,round_number,execution_order,stage,red_bracket_slot_id,blue_bracket_slot_id,status) VALUES (?,?,?,?,?,'TIEBREAK',?,?,'READY')",UUID.randomUUID(),bracket,++number,round,++order,slots.get(group.get(i)),slots.get(group.get(j)));sync(db,bracket);return brackets.get(db,date,bracket);});}
    public ResetPreview resetPreview(JdbcTemplate db,UUID bracket,UUID matchId){var root=match(db,bracket,matchId);if(root.status()!=State.COMPLETED)throw ApiException.conflict("Only completed match can be reset");var ms=brackets.rawMatches(db,bracket);var affected=MatchEngine.affected(ms.stream().map(BracketService.RawMatch::pair).toList(),root.pair().number());var impacts=new ArrayList<Impact>();boolean running=false;for(var m:ms){if(m.status()==State.CANCELLED)continue;boolean retire=m.pair().stage()==Stage.TIEBREAK&&(root.pair().stage()!=Stage.TIEBREAK||m.pair().round()>root.pair().round());if(affected.contains(m.pair().number())||retire){running|=m.status()==State.IN_PROGRESS;impacts.add(new Impact(m.id(),m.pair().number(),m.attemptId(),retire));}}return new ResetPreview(impacts,running);}
    public BracketService.View reset(JdbcTemplate db,LocalDate date,UUID bracket,UUID matchId,ResetInput body){return tx(db,()->{editableResult(db,bracket);var p=resetPreview(db,bracket,matchId);if(p.runningBlocked)throw ApiException.conflict("Cancel dependent running attempt first");if(body==null||body.reason==null||body.reason.isBlank()||body.acceptedAttemptIds==null||body.retireMatchIds==null)throw ApiException.bad("Provide reason and confirmed affected IDs");var accepted=p.affected.stream().map(Impact::acceptedAttemptId).filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());var retired=p.affected.stream().filter(Impact::retire).map(Impact::matchId).collect(java.util.stream.Collectors.toSet());if(!accepted.equals(new HashSet<>(body.acceptedAttemptIds))||!retired.equals(new HashSet<>(body.retireMatchIds)))throw ApiException.conflict("Impact changed; refresh preview");for(var i:p.affected){if(i.acceptedAttemptId!=null)db.update("INSERT INTO result_invalidations(id,bracket_id,match_id,attempt_id,reason) VALUES (?,?,?,?,?)",UUID.randomUUID(),bracket,i.matchId,i.acceptedAttemptId,body.reason);db.update("UPDATE matches SET accepted_attempt_id=NULL,status=?::match_status WHERE id=?",i.retire?"CANCELLED":"WAITING",i.matchId);}sync(db,bracket);return brackets.get(db,date,bracket);});}
    /** Record a corrected result without pretending that another physical bout occurred. */
    public Attempt correct(JdbcTemplate db,LocalDate date,UUID bracket,UUID matchId,CorrectInput body){return tx(db,()->{
        var h=editableResult(db,bracket);var m=match(db,bracket,matchId);
        if(m.status()!=State.COMPLETED||m.attemptId()==null)throw ApiException.conflict("Completed result required");
        if(body==null||body.confirmation==null||body.result==null||body.result.fought==null)throw ApiException.bad("Confirmation and corrected result required");
        var previous=attempt(db,bracket,matchId,m.attemptId());var f=body.result;int count=judgeCount(db,h);Score s;
        try{s=MatchEngine.validate(h.format(),m.pair().stage(),new Score(f.outcome,f.redScore,f.blueScore,f.decisionType,f.fought,f.comment),count);}catch(IllegalArgumentException ex){throw ApiException.bad(ex.getMessage());}
        validateJudges(s,f.judges,count);
        reset(db,date,bracket,matchId,body.confirmation);
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO match_attempts(id,match_id,attempt_number,red_entry_id,blue_entry_id,parameters,started_at,finished_at,status,corrected_from_attempt_id) SELECT ?,match_id,(SELECT max(x.attempt_number)+1 FROM match_attempts x WHERE x.match_id=match_attempts.match_id),red_entry_id,blue_entry_id,parameters,started_at,finished_at,'FINISHED',id FROM match_attempts WHERE id=?",id,previous.id);
        db.update("INSERT INTO match_results(attempt_id,outcome,red_score,blue_score,decision_type,fought,comment) VALUES (?,?::result_outcome,?,?,?::decision_type,?,?)",id,s.outcome().name(),s.redScore(),s.blueScore(),s.decisionType().name(),s.fought(),s.comment());
        if((count==5||settings(db).resultDetail()!=Detail.BASIC)&&f.judges!=null)for(var j:f.judges)db.update("INSERT INTO judge_results(attempt_id,judge_number,red_points,blue_points,vote) VALUES (?,?,?,?,?::judge_vote)",id,j.judgeNumber,j.redPoints,j.bluePoints,j.vote.name());
        db.update("UPDATE matches SET accepted_attempt_id=?,status='COMPLETED' WHERE id=?",id,matchId);sync(db,bracket);return attempt(db,bracket,matchId,id);
    });}

}
