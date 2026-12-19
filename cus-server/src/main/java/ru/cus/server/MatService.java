package ru.cus.server;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.http.HttpStatus;
import java.util.*;
import java.util.function.Supplier;
import static ru.cus.server.BracketService.Status;

/** All public operations are called inside TournamentService.withActive's serialized scope. */
@Service
public class MatService {
    private final BracketService brackets;
    MatService(BracketService brackets){this.brackets=brackets;}
    public record Mat(UUID id,int number,String name,boolean enabled,boolean controllerConnected) {}
    public record MatInput(String name,Boolean enabled) {}
    public record Queue(Mat mat,List<BracketService.Header> brackets,UUID nextMatchId) {}
    public record NextMatch(UUID matchId) {}
    public record FightItem(BracketService.Header bracket,BracketService.Match match,RegistryService.Athlete red,RegistryService.Athlete blue,UUID runningAttemptId) {}
    public record FightQueue(UUID nextMatchId,List<FightItem> fights) {}
    public record Assignment(UUID matId) {}
    public record QueueInput(List<UUID> bracketIds) {}
    private static <T> T tx(JdbcTemplate db,Supplier<T> op){return new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource()))).execute(s->op.get());}
    private static final org.springframework.jdbc.core.RowMapper<Mat> MAPPER=(r,i)->new Mat(r.getObject(1,UUID.class),r.getInt(2),r.getString(3),r.getBoolean(4),r.getBoolean(5));
    private static final String MAT_SELECT="SELECT m.id,m.number,m.name,m.enabled, EXISTS (SELECT 1 FROM access_sessions s LEFT JOIN access_grants g ON g.id=s.grant_id WHERE s.id=m.controller_session_id AND s.revoked_at IS NULL AND s.expires_at>now() AND (s.grant_id IS NULL OR (g.revoked_at IS NULL AND g.expires_at>now())) AND m.enabled) FROM mats m";
    public List<Mat> list(JdbcTemplate db){return db.query(MAT_SELECT+" WHERE m.deleted_at IS NULL ORDER BY m.number",MAPPER);}
    Mat get(JdbcTemplate db,UUID id){var rows=db.query(MAT_SELECT+" WHERE m.id=? AND m.deleted_at IS NULL",MAPPER,id);if(rows.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"Mat not found");return rows.getFirst();}
    static String name(MatInput body){if(body==null||body.name()==null||body.name().strip().isEmpty()||body.name().strip().length()>120)throw ApiException.bad("Mat name must contain 1 to 120 characters");return body.name().strip();}
    public Mat create(JdbcTemplate db,MatInput body){return tx(db,()->{var n=name(body);UUID id=UUID.randomUUID();db.update("INSERT INTO mats(id,name,enabled) VALUES (?,?,?)",id,n,body.enabled()==null||body.enabled());return get(db,id);});}
    public Mat update(JdbcTemplate db,UUID id,MatInput body){return tx(db,()->{var old=get(db,id);var n=name(body);boolean enabled=body.enabled()==null?old.enabled():body.enabled();if(!enabled&&!queueIds(db,id).isEmpty())throw ApiException.conflict("Remove or submit assigned brackets before disabling mat");if(!enabled){db.update("UPDATE access_sessions SET revoked_at=coalesce(revoked_at,now()) WHERE id=(SELECT controller_session_id FROM mats WHERE id=?) AND grant_id IN (SELECT id FROM access_grants WHERE role='ARBITER')",id);db.update("UPDATE mats SET controller_session_id=NULL WHERE id=?",id);}db.update("UPDATE mats SET name=?,enabled=? WHERE id=?",n,enabled,id);return get(db,id);});}
    public void delete(JdbcTemplate db,UUID id){tx(db,()->{get(db,id);
        for(UUID b:queueIds(db,id))notRunning(db,b);
        db.update("UPDATE brackets SET mat_id=NULL,queue_position=NULL WHERE mat_id=?",id);
        db.update("UPDATE access_sessions SET revoked_at=coalesce(revoked_at,now()) WHERE grant_id IN (SELECT id FROM access_grants WHERE mat_id=?)",id);
        db.update("UPDATE access_grants SET revoked_at=coalesce(revoked_at,now()) WHERE mat_id=?",id);
        db.update("UPDATE mats SET enabled=false,controller_session_id=NULL,next_match_id=NULL,deleted_at=now() WHERE id=?",id);return null;});}
    static List<UUID> queueIds(JdbcTemplate db,UUID id){return db.query("SELECT id FROM brackets WHERE mat_id=? ORDER BY queue_position",(r,i)->r.getObject(1,UUID.class),id);}
    static void compact(JdbcTemplate db,UUID id){if(id==null)return;var ids=queueIds(db,id);for(int i=0;i<ids.size();i++)db.update("UPDATE brackets SET queue_position=? WHERE id=?",i+1,ids.get(i));db.update("UPDATE mats SET next_match_id=NULL WHERE id=? AND next_match_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM matches m JOIN brackets b ON b.id=m.bracket_id WHERE m.id=mats.next_match_id AND b.mat_id=mats.id AND m.status='READY')",id);}
    public Queue queue(JdbcTemplate db,UUID id){var mat=get(db,id);UUID next=db.query("SELECT m.next_match_id FROM mats m JOIN matches f ON f.id=m.next_match_id JOIN brackets b ON b.id=f.bracket_id WHERE m.id=? AND b.mat_id=m.id AND f.status='READY' AND (b.status<>'READY' OR EXISTS (SELECT 1 FROM categories c WHERE c.id=b.category_id AND c.approved_revision_id=b.category_revision_id AND NOT c.archived))",(r,i)->r.getObject(1,UUID.class),id).stream().findFirst().orElse(null);
        return new Queue(mat,brackets.list(db,new BracketFilter(null,null,null,null,null,null,null,false,id,true)),next);}
    public FightQueue fights(JdbcTemplate db,java.time.LocalDate date,UUID mat){
        var q=queue(db,mat);var fights=new LinkedHashMap<UUID,FightItem>();var priorities=new ArrayList<MatFightOrder.Item>();
        var running=new HashMap<UUID,UUID>();db.query("SELECT a.match_id,a.id FROM match_attempts a JOIN matches m ON m.id=a.match_id JOIN brackets b ON b.id=m.bracket_id WHERE b.mat_id=? AND a.status='IN_PROGRESS'",
            (r,i)->{running.put(r.getObject(1,UUID.class),r.getObject(2,UUID.class));return i;},mat);
        for(var h:q.brackets()){
            if(h.status()==Status.READY&&!h.currentRevision()||h.status()==Status.COMPLETED)continue;
            var view=brackets.get(db,date,h.id());var people=new HashMap<UUID,RegistryService.Athlete>();view.slots().forEach(s->{if(s.entryId()!=null)people.put(s.entryId(),s.athlete());});
            int lastMain=view.matches().stream().filter(m->m.stage()==BracketEngine.Stage.MAIN&&m.roundNumber()!=null).mapToInt(BracketService.Match::roundNumber).max().orElse(1);
            view.matches().stream().filter(m->m.status()==BracketEngine.State.READY||m.status()==BracketEngine.State.IN_PROGRESS)
                .forEach(m->{fights.put(m.id(),new FightItem(h,m,people.get(m.redEntryId()),people.get(m.blueEntryId()),running.get(m.id())));
                    priorities.add(new MatFightOrder.Item(m.id(),MatFightOrder.round(m.stage(),m.roundNumber(),lastMain),h.queuePosition()==null?Integer.MAX_VALUE:h.queuePosition(),m.executionOrder(),m.status()==BracketEngine.State.IN_PROGRESS));});
        }
        return new FightQueue(q.nextMatchId(),MatFightOrder.order(priorities,q.nextMatchId()).stream().map(fights::get).toList());
    }
    public Queue nextMatch(JdbcTemplate db,UUID mat,NextMatch body){return tx(db,()->{var target=get(db,mat);if(!target.enabled())throw ApiException.conflict("Mat is disabled");UUID match=body==null?null:body.matchId();
        if(match!=null&&db.query("SELECT f.id FROM matches f JOIN brackets b ON b.id=f.bracket_id JOIN categories c ON c.id=b.category_id WHERE f.id=? AND b.mat_id=? AND f.status='READY' AND (b.status<>'READY' OR (c.approved_revision_id=b.category_revision_id AND NOT c.archived))",(r,i)->r.getObject(1,UUID.class),match,mat).isEmpty())throw ApiException.conflict("Next match must be ready on this mat");
        db.update("UPDATE mats SET next_match_id=? WHERE id=?",match,mat);return queue(db,mat);});}
    static void validateOrder(List<UUID> current,List<UUID> proposed){if(proposed==null||proposed.size()!=current.size()||!new HashSet<>(proposed).equals(new HashSet<>(current)))throw ApiException.conflict("Queue changed or invalid; provide every current bracket ID exactly once");}
    public Queue order(JdbcTemplate db,UUID id,QueueInput body){return tx(db,()->{get(db,id);var current=queueIds(db,id);var proposed=body==null?null:body.bracketIds();validateOrder(current,proposed);for(int i=0;i<proposed.size();i++)db.update("UPDATE brackets SET queue_position=? WHERE id=?",i+1,proposed.get(i));return queue(db,id);});}
    private static void notRunning(JdbcTemplate db,UUID bracket){if(!db.query("SELECT id FROM matches WHERE bracket_id=? AND status='IN_PROGRESS' LIMIT 1",(r,i)->r.getObject(1,UUID.class),bracket).isEmpty())throw ApiException.conflict("Finish or cancel running match before moving bracket");}
    static void requireMatAvailable(JdbcTemplate db,UUID mat,UUID bracket){if(mat==null)return; // secretary-only compatibility until access roles are introduced
        if(!db.query("SELECT m.id FROM matches m JOIN brackets b ON b.id=m.bracket_id WHERE b.mat_id=? AND b.id<>? AND m.status='IN_PROGRESS' LIMIT 1",(r,i)->r.getObject(1,UUID.class),mat,bracket).isEmpty())throw ApiException.conflict("Another match is running on this mat");}
    static void requireAssignable(Status status,boolean currentRevision,boolean reopen){if(reopen){if(status!=Status.SUBMITTED)throw ApiException.conflict("Only a submitted bracket can be reopened");}else if(status==Status.CANCELLED||status==Status.SUBMITTED)throw ApiException.conflict("Bracket is closed; reopen submitted bracket explicitly");if(status==Status.READY&&!currentRevision)throw ApiException.conflict("Category revision changed; cancel and redraw");}
    public BracketService.Header assign(JdbcTemplate db,UUID id,Assignment body,boolean reopen){return tx(db,()->{
        if(body==null||body.matId()==null)throw ApiException.bad("matId required");var h=brackets.header(db,id);requireAssignable(h.status(),h.currentRevision(),reopen);var mat=get(db,body.matId());if(!mat.enabled())throw ApiException.conflict("Mat is disabled");if(!reopen&&Objects.equals(h.matId(),mat.id()))return h;
        notRunning(db,id);var ids=queueIds(db,mat.id());db.update("UPDATE brackets SET mat_id=?,queue_position=?,status=?::bracket_status WHERE id=?",mat.id(),ids.size()+1,(reopen?Status.COMPLETED:h.status()).name(),id);compact(db,h.matId());return brackets.header(db,id);
    });}
    public BracketService.Header recall(JdbcTemplate db,UUID id){return tx(db,()->{var h=brackets.header(db,id);if(h.matId()==null)return h;notRunning(db,id);db.update("UPDATE brackets SET mat_id=NULL,queue_position=NULL WHERE id=?",id);compact(db,h.matId());return brackets.header(db,id);});}
    public BracketService.Header submit(JdbcTemplate db,UUID id){return tx(db,()->{var h=brackets.header(db,id);if(h.status()==Status.SUBMITTED)return h;if(h.status()!=Status.COMPLETED||h.matId()==null)throw ApiException.conflict("Only a completed assigned bracket can be submitted");notRunning(db,id);db.update("UPDATE brackets SET status='SUBMITTED',mat_id=NULL,queue_position=NULL WHERE id=?",id);compact(db,h.matId());return brackets.header(db,id);});}
}
