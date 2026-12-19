package ru.cus.server;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.http.HttpStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import static ru.cus.server.BracketEngine.*;

@Service
public class BracketService {
    private final TotalService totals;
    private final RegistryService registry;
    BracketService(TotalService totals,RegistryService registry){this.totals=totals;this.registry=registry;}
    public enum Status { READY, IN_PROGRESS, COMPLETED, SUBMITTED, CANCELLED }
    public record DrawInput(Boolean thirdPlaceMatch) {}
    public record DrawBatchInput(List<UUID> categoryIds,Boolean thirdPlaceMatch) {}
    public record Settings(Boolean thirdPlaceMatch) {}
    public record SlotsInput(List<UUID> entryIds) {}
    public record SwapInput(UUID firstEntryId,UUID secondEntryId) {}
    public record OrderInput(List<Integer> matchNumbers) {}
    public record Header(UUID id,int number,UUID categoryId,UUID categoryRevisionId,Format format,boolean thirdPlaceMatch,Status status,OffsetDateTime createdAt,UUID disciplineId,String categoryName,boolean currentRevision,int ageMin,int ageMax,RegistryService.Sex sex,UUID matId,Integer queuePosition) {}
    public record Slot(UUID id,int position,UUID entryId,RegistryService.Athlete athlete) {}
    public record Match(UUID id,int number,Integer roundNumber,int executionOrder,Stage stage,Source redSource,Source blueSource,State status,UUID redEntryId,UUID blueEntryId,UUID byeWinnerEntryId,UUID acceptedAttemptId,MatchEngine.Score result) {}
    public record View(Header bracket,JsonNode categoryParameters,List<Slot> slots,List<Match> matches) {}
    record RawSlot(UUID id,int position,UUID entryId) {}
    record RawMatch(UUID id,Pair pair,int executionOrder,State status,UUID attemptId) {}
    private static <T> T tx(JdbcTemplate db,Supplier<T> op){return new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource()))).execute(s->op.get());}
    private static <T> T one(List<T> rows,String name){if(rows.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,name+" not found");return rows.getFirst();}
    private static final String HEAD="""
        SELECT b.id,b.number,b.category_id,b.category_revision_id,b.format::text,b.third_place_match,b.status::text,b.created_at,
               r.discipline_id,r.parameters->>'name',COALESCE(c.approved_revision_id=b.category_revision_id AND NOT c.archived,false),
               (r.parameters->>'ageMin')::integer,(r.parameters->>'ageMax')::integer,r.parameters->>'sex',b.mat_id,b.queue_position,
               d.code,r.parameters->>'rankMin',r.parameters->>'rankMax',(r.parameters->>'weightMin')::numeric,(r.parameters->>'weightMax')::numeric
        FROM brackets b JOIN category_revisions r ON r.id=b.category_revision_id JOIN categories c ON c.id=b.category_id JOIN disciplines d ON d.id=r.discipline_id
        """;
    private static final RowMapper<Header> HEADER=(r,i)->new Header(r.getObject(1,UUID.class),r.getInt(2),r.getObject(3,UUID.class),r.getObject(4,UUID.class),Format.valueOf(r.getString(5)),r.getBoolean(6),Status.valueOf(r.getString(7)),r.getObject(8,OffsetDateTime.class),r.getObject(9,UUID.class),CategoryDisplay.title(r.getString(17),r.getString(14),r.getInt(12),r.getInt(13),r.getString(18),r.getString(19),r.getBigDecimal(20),r.getBigDecimal(21)),r.getBoolean(11),r.getInt(12),r.getInt(13),RegistryService.Sex.valueOf(r.getString(14)),r.getObject(15,UUID.class),r.getObject(16,Integer.class));
    public List<Header> list(JdbcTemplate db,UUID categoryId,UUID disciplineId,boolean includeCancelled){
        return list(db,new BracketFilter(categoryId,disciplineId,null,null,null,null,null,includeCancelled));
    }
    List<Header> list(JdbcTemplate db,BracketFilter filter){
        var where=filter.where();
        return db.query(HEAD+where.sql()+(filter.matId()!=null?" ORDER BY b.queue_position":" ORDER BY b.number"),HEADER,where.args().toArray());
    }
    Header header(JdbcTemplate db,UUID id){return one(db.query(HEAD+" WHERE b.id=?",HEADER,id),"Bracket");}
    public Settings settings(JdbcTemplate db){var v=db.query("SELECT (value #>> '{}')::boolean FROM tournament_settings WHERE key='third_place_match'",(r,i)->r.getBoolean(1));return new Settings(v.isEmpty()?null:v.getFirst());}
    public Settings settings(JdbcTemplate db,Settings body){if(body==null||body.thirdPlaceMatch()==null)throw ApiException.bad("thirdPlaceMatch required");db.update("INSERT INTO tournament_settings(key,value) VALUES ('third_place_match',to_jsonb(?::boolean)) ON CONFLICT(key) DO UPDATE SET value=excluded.value",body.thirdPlaceMatch());return settings(db);}
    public View draw(JdbcTemplate db,LocalDate date,UUID categoryId,DrawInput body){return tx(db,()->{
        var c=totals.get(db,date,categoryId).category();
        if(c.archived()||c.approvedRevisionId()==null)throw ApiException.conflict("Category must have a current approved revision");
        var revision=totals.revision(db,categoryId,c.approvedRevisionId());
        if(!list(db,categoryId,null,false).isEmpty())throw ApiException.conflict("Category already has a bracket; cancel it explicitly before drawing again");
        var entries=revision.members().stream().map(TotalService.RevisionMember::entryId).toList();
        if(!db.query("""
            SELECT s.entry_id FROM bracket_slots s JOIN brackets b ON b.id=s.bracket_id
            JOIN category_revision_members m ON m.entry_id=s.entry_id
            WHERE m.revision_id=? AND b.status<>'CANCELLED' LIMIT 1
            """,(r,i)->r.getObject(1,UUID.class),revision.id()).isEmpty())throw ApiException.conflict("An entry is already in another non-cancelled bracket");
        Format format;try{format=BracketEngine.format(entries.size());}catch(IllegalArgumentException ex){throw ApiException.bad(ex.getMessage());}
        Boolean bronze=body==null?null:body.thirdPlaceMatch();
        if(format==Format.OLYMPIC&&entries.size()>2){if(bronze==null)bronze=settings(db).thirdPlaceMatch();if(bronze==null)throw ApiException.bad("Choose thirdPlaceMatch or set tournament default");}
        else bronze=false;
        var affinities=new HashMap<UUID,BracketEngine.Affinity>();
        db.query("SELECT e.id,a.club_id,a.coach_id FROM entries e JOIN athletes a ON a.id=e.athlete_id JOIN category_revision_members m ON m.entry_id=e.id WHERE m.revision_id=?",(r,i)->{affinities.put(r.getObject(1,UUID.class),new BracketEngine.Affinity(r.getObject(2,UUID.class),r.getObject(3,UUID.class)));return 0;},revision.id());
        Plan plan=BracketEngine.draw(entries,Boolean.TRUE.equals(bronze),new java.security.SecureRandom(),affinities);UUID id=UUID.randomUUID();
        db.update("INSERT INTO brackets(id,category_id,category_revision_id,format,third_place_match) VALUES (?,?,?,?::bracket_format,?)",id,categoryId,revision.id(),plan.format().name(),plan.thirdPlaceMatch());
        Map<Integer,UUID> slotIds=new HashMap<>(),matchIds=new HashMap<>();
        for(int i=0;i<plan.slots().size();i++){UUID sid=UUID.randomUUID();slotIds.put(i+1,sid);db.update("INSERT INTO bracket_slots(id,bracket_id,category_revision_id,entry_id,position) VALUES (?,?,?,?,?)",sid,id,revision.id(),plan.slots().get(i),i+1);}
        var resolved=resolve(plan.slots(),plan.matches());
        for(Pair m:plan.matches()){
            UUID mid=UUID.randomUUID();matchIds.put(m.number(),mid);Source r=m.red(),b=m.blue();
            db.update("""
                INSERT INTO matches(id,bracket_id,number,round_number,execution_order,stage,red_bracket_slot_id,blue_bracket_slot_id,red_source_match_id,blue_source_match_id,red_source_outcome,blue_source_outcome,status)
                VALUES (?,?,?,?,?,?::match_stage,?,?,?,?,?::source_outcome,?::source_outcome,?::match_status)
                """,mid,id,m.number(),m.round(),m.number(),m.stage().name(),slotIds.get(r.position()),slotIds.get(b.position()),matchIds.get(r.matchNumber()),matchIds.get(b.matchNumber()),r.outcome()==null?null:r.outcome().name(),b.outcome()==null?null:b.outcome().name(),resolved.get(m.number()).status().name());
        }
        return get(db,date,id);
    });}
    public List<Header> drawBatch(JdbcTemplate db,LocalDate date,DrawBatchInput body){
        if(body==null||body.categoryIds()==null||body.categoryIds().isEmpty()||body.categoryIds().size()>2000||body.categoryIds().stream().anyMatch(Objects::isNull)||new HashSet<>(body.categoryIds()).size()!=body.categoryIds().size())throw ApiException.bad("Provide distinct categories (1..2000)");
        return tx(db,()->body.categoryIds().stream().map(id->draw(db,date,id,new DrawInput(body.thirdPlaceMatch())).bracket()).toList());
    }
    List<RawSlot> rawSlots(JdbcTemplate db,UUID id){return db.query("SELECT id,position,entry_id FROM bracket_slots WHERE bracket_id=? ORDER BY position",(r,i)->new RawSlot(r.getObject(1,UUID.class),r.getInt(2),r.getObject(3,UUID.class)),id);}
    private static Source source(Integer slot,Integer match,String outcome){return new Source(slot,match,outcome==null?null:Outcome.valueOf(outcome));}
    List<RawMatch> rawMatches(JdbcTemplate db,UUID id){return db.query("""
        SELECT m.id,m.number,m.round_number,m.execution_order,m.stage::text,rs.position,bs.position,rm.number,bm.number,m.red_source_outcome::text,m.blue_source_outcome::text,m.status::text,m.accepted_attempt_id
        FROM matches m LEFT JOIN bracket_slots rs ON rs.id=m.red_bracket_slot_id LEFT JOIN bracket_slots bs ON bs.id=m.blue_bracket_slot_id
        LEFT JOIN matches rm ON rm.id=m.red_source_match_id LEFT JOIN matches bm ON bm.id=m.blue_source_match_id
        WHERE m.bracket_id=? ORDER BY m.number
        """,(r,i)->new RawMatch(r.getObject(1,UUID.class),new Pair(r.getInt(2),r.getObject(3,Integer.class),Stage.valueOf(r.getString(5)),source(r.getObject(6,Integer.class),r.getObject(8,Integer.class),r.getString(10)),source(r.getObject(7,Integer.class),r.getObject(9,Integer.class),r.getString(11))),r.getInt(4),State.valueOf(r.getString(12)),r.getObject(13,UUID.class)),id);}
    public View get(JdbcTemplate db,LocalDate date,UUID id){
        Header h=header(db,id);var revision=totals.revision(db,h.categoryId(),h.categoryRevisionId());var raw=rawSlots(db,id);var matches=rawMatches(db,id);
        var entryIds=raw.stream().map(RawSlot::entryId).toList();var accepted=MatchService.accepted(db,id);var resolved=MatchEngine.resolve(entryIds,matches.stream().map(RawMatch::pair).toList(),accepted,matches.stream().filter(m->m.status()==State.IN_PROGRESS).map(m->m.pair().number()).collect(java.util.stream.Collectors.toSet()));
        var athletes=new HashMap<UUID,RegistryService.Athlete>();registry.athletes(db,date,null).forEach(a->athletes.put(a.id(),a));
        var entries=new HashMap<UUID,RegistryService.Entry>();registry.entries(db,null,h.disciplineId()).forEach(e->entries.put(e.id(),e));
        var slots=raw.stream().map(s->new Slot(s.id(),s.position(),s.entryId(),s.entryId()==null?null:athletes.get(entries.get(s.entryId()).athleteId()))).toList();
        var views=matches.stream().map(m->{var p=m.pair();var r=resolved.get(p.number());return new Match(m.id(),p.number(),p.round(),m.executionOrder(),p.stage(),p.red(),p.blue(),m.status(),r.redEntryId(),r.blueEntryId(),r.byeWinnerEntryId(),m.attemptId(),accepted.containsKey(p.number())?accepted.get(p.number()).score():null);}).toList();
        return new View(h,revision.parameters(),slots,views);
    }
    private Header mutable(JdbcTemplate db,UUID id,boolean requireCurrent){var h=header(db,id);if(h.status()!=Status.READY||rawMatches(db,id).stream().anyMatch(m->m.attemptId()!=null||!Set.of(State.READY,State.WAITING,State.BYE).contains(m.status())))throw ApiException.conflict("Only an unstarted READY bracket can be changed at this stage");if(requireCurrent&&!h.currentRevision())throw ApiException.conflict("Category approval changed; cancel and redraw after approval");return h;}
    public View slots(JdbcTemplate db,LocalDate date,UUID id,SlotsInput body){return tx(db,()->{
        mutable(db,id,true);var slots=rawSlots(db,id);var matches=rawMatches(db,id);var pairs=matches.stream().map(RawMatch::pair).toList();var next=body==null?null:body.entryIds();
        try{validateSlots(slots.stream().map(RawSlot::entryId).toList(),next,pairs);}catch(IllegalArgumentException ex){throw ApiException.bad(ex.getMessage());}
        // Clear first to avoid transient unique conflicts when swapping entries.
        db.update("UPDATE bracket_slots SET entry_id=NULL WHERE bracket_id=?",id);
        for(int i=0;i<slots.size();i++)db.update("UPDATE bracket_slots SET entry_id=? WHERE id=?",next.get(i),slots.get(i).id());
        var resolved=resolve(next,pairs);for(var m:matches)db.update("UPDATE matches SET status=?::match_status WHERE id=?",resolved.get(m.pair().number()).status().name(),m.id());
        return get(db,date,id);
    });}
    public View swap(JdbcTemplate db,LocalDate date,UUID id,SwapInput body){return tx(db,()->{
        mutable(db,id,true);
        if(body==null||body.firstEntryId()==null||body.secondEntryId()==null||body.firstEntryId().equals(body.secondEntryId()))throw ApiException.bad("Two distinct participants required");
        var next=new ArrayList<>(rawSlots(db,id).stream().map(RawSlot::entryId).toList());
        int a=next.indexOf(body.firstEntryId()),b=next.indexOf(body.secondEntryId());
        if(a<0||b<0)throw ApiException.conflict("Participants changed; refresh bracket");
        Collections.swap(next,a,b);return slots(db,date,id,new SlotsInput(next));
    });}
    public View corners(JdbcTemplate db,LocalDate date,UUID id,UUID matchId){return tx(db,()->{
        mutable(db,id,true);
        var m=rawMatches(db,id).stream().filter(x->x.id().equals(matchId)).findFirst().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Match not found"));
        if(m.status()==State.BYE)throw ApiException.conflict("No contest");
        // Swap the two source expressions, not slot occupants: this affects only this bout.
        db.update("""
            UPDATE matches SET red_bracket_slot_id=blue_bracket_slot_id,blue_bracket_slot_id=red_bracket_slot_id,
                red_source_match_id=blue_source_match_id,blue_source_match_id=red_source_match_id,
                red_source_outcome=blue_source_outcome,blue_source_outcome=red_source_outcome
            WHERE bracket_id=? AND id=?
            """,id,matchId);
        return get(db,date,id);
    });}
    public View order(JdbcTemplate db,LocalDate date,UUID id,OrderInput body){return tx(db,()->{
        var h=header(db,id);if(h.status()==Status.READY)mutable(db,id,true);else if(h.status()!=Status.IN_PROGRESS)throw ApiException.conflict("Bracket is not editable");var matches=rawMatches(db,id);var numbers=body==null?null:body.matchNumbers();var required=matches.stream().map(m->m.pair().number()).toList();
        if(numbers==null||numbers.size()!=required.size()||!new HashSet<>(numbers).equals(new HashSet<>(required)))throw ApiException.bad("Provide every match number exactly once");
        for(int i=0;i<numbers.size();i++)db.update("UPDATE matches SET execution_order=? WHERE bracket_id=? AND number=?",i+1,id,numbers.get(i));
        return get(db,date,id);
    });}
    public View cancel(JdbcTemplate db,LocalDate date,UUID id){return tx(db,()->{var h=header(db,id);if(h.status()==Status.CANCELLED)return get(db,date,id);
        // Keep all attempts and results, but remove their acceptance and close active attempts.
        for(var match:rawMatches(db,id))if(match.attemptId()!=null)
            db.update("INSERT INTO result_invalidations(id,bracket_id,match_id,attempt_id,reason) VALUES (?,?,?,?,?)",UUID.randomUUID(),id,match.id(),match.attemptId(),"Пулька отменена организатором");
        db.update("UPDATE match_attempts SET status='CANCELLED',finished_at=now() WHERE status='IN_PROGRESS' AND match_id IN (SELECT id FROM matches WHERE bracket_id=?)",id);
        db.update("UPDATE matches SET accepted_attempt_id=NULL,status='CANCELLED' WHERE bracket_id=?",id);
        db.update("UPDATE brackets SET status='CANCELLED',mat_id=NULL,queue_position=NULL WHERE id=?",id);MatService.compact(db,h.matId());
        if(h.matId()!=null)db.update("""
            UPDATE mats SET controller_session_id=NULL WHERE id=?
            AND controller_session_id IN (SELECT s.id FROM access_sessions s LEFT JOIN access_grants g ON g.id=s.grant_id WHERE s.grant_id IS NULL OR g.role='CHIEF_JUDGE')
            AND NOT EXISTS (SELECT 1 FROM brackets b JOIN matches m ON m.bracket_id=b.id WHERE b.mat_id=? AND m.status='IN_PROGRESS')
            """,h.matId(),h.matId());
        return get(db,date,id);});}
}

