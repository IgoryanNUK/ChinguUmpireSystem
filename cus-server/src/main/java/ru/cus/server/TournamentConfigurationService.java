package ru.cus.server;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;

/** Writes existing tournament configuration atomically; no change to drawn brackets/results. */
@Service
public class TournamentConfigurationService {
    public record Configuration(Boolean thirdPlaceMatch, MatchService.Detail resultDetail,
                                List<TournamentService.Discipline> disciplines, boolean ageReferenceEditable) {}
    public record Input(Boolean thirdPlaceMatch, MatchService.Detail resultDetail, Map<UUID,Boolean> enabledDisciplines) {}

    private List<TournamentService.Discipline> disciplines(JdbcTemplate db) {
        return db.query("SELECT id,code,name,participant_type::text,enabled FROM disciplines ORDER BY code",
                (r,i)->new TournamentService.Discipline(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),r.getBoolean(5)));
    }
    Configuration read(JdbcTemplate db) {
        var third=db.query("SELECT (value #>> '{}')::boolean FROM tournament_settings WHERE key='third_place_match'",(r,i)->r.getBoolean(1));
        var detail=db.query("SELECT value #>> '{}' FROM tournament_settings WHERE key='result_detail'",(r,i)->r.getString(1));
        return new Configuration(third.isEmpty()?null:third.getFirst(),detail.isEmpty()?MatchService.Detail.BASIC:MatchService.Detail.valueOf(detail.getFirst()),
                disciplines(db),!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS (SELECT 1 FROM athletes)",Boolean.class)));
    }
    Configuration update(JdbcTemplate db, Input body) {
        if(body==null || body.resultDetail()==null || body.enabledDisciplines()==null ||
                body.enabledDisciplines().values().stream().anyMatch(Objects::isNull) || !body.enabledDisciplines().containsValue(true))
            throw ApiException.bad("Select at least one discipline and result detail");
        return new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource()))).execute(tx -> {
            var current=read(db);
            var ids=new HashSet<UUID>();
            current.disciplines().forEach(d->ids.add(d.id()));
            if(!ids.equals(body.enabledDisciplines().keySet())) throw ApiException.conflict("Disciplines changed; reload settings");
            for(var d:current.disciplines()) {
                boolean enabled=body.enabledDisciplines().get(d.id());
                if(d.enabled()&&!enabled && Boolean.TRUE.equals(db.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM entries WHERE discipline_id=?)
                        OR EXISTS(SELECT 1 FROM categories WHERE discipline_id=?)
                    """,Boolean.class,d.id(),d.id())))
                    throw ApiException.conflict("Cannot disable discipline with registrations or categories");
                if(d.enabled()!=enabled) db.update("UPDATE disciplines SET enabled=? WHERE id=?",enabled,d.id());
            }
            // Null means the unconfigured default, not false. Once configured, require an explicit yes/no.
            if(body.thirdPlaceMatch()==null) {
                if(current.thirdPlaceMatch()!=null) throw ApiException.bad("thirdPlaceMatch required");
            } else db.update("""
                INSERT INTO tournament_settings(key,value) VALUES ('third_place_match',to_jsonb(?::boolean))
                ON CONFLICT(key) DO UPDATE SET value=excluded.value
                """,body.thirdPlaceMatch());
            db.update("""
                INSERT INTO tournament_settings(key,value) VALUES ('result_detail',to_jsonb(?::text))
                ON CONFLICT(key) DO UPDATE SET value=excluded.value
                """,body.resultDetail().name());
            return read(db);
        });
    }
}
