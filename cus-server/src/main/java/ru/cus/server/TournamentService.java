package ru.cus.server;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;

@Service
public class TournamentService {
    private static final String COLUMNS = "id,database_name,name,start_date,end_date,age_reference_date,location,description,status::text,database_state::text,created_at";
    private static final RowMapper<Tournament> ROW = (rs, i) -> new Tournament(
            rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getObject(4, LocalDate.class),
            rs.getObject(5, LocalDate.class), rs.getObject(6, LocalDate.class), rs.getString(7), rs.getString(8),
            rs.getString(9), rs.getString(10), rs.getObject(11, OffsetDateTime.class));
    private final DatabaseManager db;
    private HikariDataSource activePool;
    private UUID activeId;
    private UUID activationId = UUID.randomUUID();
    synchronized UUID activationId() { return activationId; }
    TournamentService(DatabaseManager db) { this.db = db; }
    public record Tournament(UUID id, String databaseName, String name, LocalDate startDate, LocalDate endDate,
                             LocalDate ageReferenceDate, String location, String description, String status,
                             String databaseState, OffsetDateTime createdAt) {}
    public record CreateRequest(String name, LocalDate startDate, LocalDate endDate, LocalDate ageReferenceDate,
                                String location, String description, UUID copyFromId, Boolean activate) {}
    public record Discipline(UUID id, String code, String name, String participantType, boolean enabled) {}
    @PostConstruct synchronized void restore() {
        // A crashed creation must not appear as a ready tournament.
        db.system().update("UPDATE tournaments SET database_state='FAILED' WHERE database_state='CREATING'");
        List<String> ids = db.system().queryForList("SELECT value #>> '{}' FROM system_settings WHERE key='active_tournament_id'", String.class);
        if (!ids.isEmpty() && ids.getFirst() != null) {
            try { open(UUID.fromString(ids.getFirst())); }
            catch (RuntimeException e) {
                LoggerFactory.getLogger(getClass()).warn("Could not reopen active tournament; explicit open required", e);
                db.system().update("DELETE FROM system_settings WHERE key='active_tournament_id'");
            }
        }
    }
    public synchronized List<Tournament> list() {
        return db.system().query("SELECT " + COLUMNS + " FROM tournaments WHERE deleted_at IS NULL ORDER BY created_at DESC", ROW);
    }
    public synchronized Tournament get(UUID id) {
        return db.system().query("SELECT " + COLUMNS + " FROM tournaments WHERE id=? AND deleted_at IS NULL", ROW, id).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Tournament not found"));
    }
    /** Reversible removal: the registry's hidden rows still own their databases. */
    public synchronized List<Tournament> trash() {
        return db.system().query("SELECT " + COLUMNS + " FROM tournaments WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC", ROW);
    }
    public synchronized void delete(UUID id) {
        if (Objects.equals(id, activeId)) throw ApiException.conflict("Close active tournament before deleting");
        Tournament t = get(id);
        if ("CREATING".equals(t.databaseState())) throw ApiException.conflict("Tournament creation is in progress");
        if (db.system().update("UPDATE tournaments SET deleted_at=now() WHERE id=? AND deleted_at IS NULL", id)!=1)
            throw new ApiException(HttpStatus.NOT_FOUND,"Tournament not found");
    }
    public synchronized Tournament restoreDeleted(UUID id) {
        if (db.system().update("UPDATE tournaments SET deleted_at=NULL WHERE id=? AND deleted_at IS NOT NULL", id)!=1)
            throw new ApiException(HttpStatus.NOT_FOUND,"Deleted tournament not found");
        return get(id);
    }
    public record UpdateRequest(String name, LocalDate startDate, LocalDate endDate, LocalDate ageReferenceDate,
                                String location, String description) {}
    public synchronized Tournament updateMetadata(UUID id, UpdateRequest request) {
        if (request==null || request.name()==null || request.name().isBlank() || request.name().length()>300
                || request.startDate()==null || request.endDate()==null || request.ageReferenceDate()==null
                || request.endDate().isBefore(request.startDate())
                || (request.location()!=null && request.location().length()>500)
                || (request.description()!=null && request.description().length()>10000))
            throw ApiException.bad("Invalid tournament metadata");
        return withActive(id,true,(jdbc,t)->{
            if (!t.ageReferenceDate().equals(request.ageReferenceDate())
                    && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM athletes)",Boolean.class)))
                throw ApiException.conflict("Age reference date cannot change after athletes have been registered");
            db.system().update("UPDATE tournaments SET name=?,start_date=?,end_date=?,age_reference_date=?,location=?,description=? WHERE id=? AND deleted_at IS NULL",
                    request.name().strip(),request.startDate(),request.endDate(),request.ageReferenceDate(),request.location(),request.description(),id);
            return get(id);
        });
    }
    public synchronized Tournament active() { return activeId == null ? null : get(activeId); }
    public synchronized Tournament create(CreateRequest request) {
        if (request == null || request.name() == null || request.name().isBlank() || request.name().length() > 300 || request.startDate() == null)
            throw ApiException.bad("Name (max 300 characters) and startDate are required");
        LocalDate end = request.endDate() == null ? request.startDate() : request.endDate();
        LocalDate age = request.ageReferenceDate() == null ? request.startDate() : request.ageReferenceDate();
        if (end.isBefore(request.startDate())) throw ApiException.bad("endDate cannot precede startDate");
        if ((request.location()!=null && request.location().length()>500) || (request.description()!=null && request.description().length()>10000))
            throw ApiException.bad("Location or description is too long");
        Tournament source = request.copyFromId() == null ? null : requireReady(request.copyFromId());
        UUID id = UUID.randomUUID();
        String databaseName = "tournament_" + id.toString().replace("-", "");
        db.system().update("INSERT INTO tournaments(id,database_name,name,start_date,end_date,age_reference_date,location,description) VALUES (?,?,?,?,?,?,?,?)",
                id, databaseName, request.name().strip(), request.startDate(), end, age, request.location(), request.description());
        try {
            db.create(databaseName);
            try (HikariDataSource pool = db.migratedPool(databaseName, "tournament")) {
                if (source != null) copySettings(source, new JdbcTemplate(pool));
            }
            db.system().update("UPDATE tournaments SET database_state='READY' WHERE id=?", id);
        } catch (Exception e) {
            LoggerFactory.getLogger(getClass()).error("Tournament creation failed: {}", id, e);
            try { db.system().update("UPDATE tournaments SET database_state='FAILED' WHERE id=?", id); }
            catch (RuntimeException markFailure) { e.addSuppressed(markFailure); }
            // Do not automatically drop a DB; keep the failed record for controlled maintenance.
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Database creation failed; tournament ID: " + id);
        }
        // Creation succeeded independently of optional activation.
        return Boolean.FALSE.equals(request.activate()) ? get(id) : open(id);
    }
    private void copySettings(Tournament source, JdbcTemplate target) {
        try (HikariDataSource pool = db.migratedPool(source.databaseName(), "tournament")) {
            JdbcTemplate from = new JdbcTemplate(pool);
            // Copy configuration only; never copy participants or actual categories.
            from.query("SELECT key,value::text FROM tournament_settings WHERE key IN ('audit_enabled','result_detail','third_place_match')", rs -> {
                target.update("INSERT INTO tournament_settings(key,value) VALUES (?,?::jsonb) ON CONFLICT(key) DO UPDATE SET value=excluded.value", rs.getString(1), rs.getString(2));
            });
            target.update("DELETE FROM disciplines");
            Map<UUID,UUID> disciplineIds = new HashMap<>(), boutIds = new HashMap<>();
            from.query("SELECT id,code,name,participant_type::text,enabled FROM disciplines", rs -> {
                UUID newId = UUID.randomUUID();
                disciplineIds.put(rs.getObject(1,UUID.class),newId);
                target.update("INSERT INTO disciplines(id,code,name,participant_type,enabled) VALUES (?,?,?,?::participant_type,?)", newId, rs.getString(2), rs.getString(3), rs.getString(4), rs.getBoolean(5));
            });
            from.query("SELECT id,discipline_id,name,parameters::text FROM bout_rules", rs -> {
                UUID newId=UUID.randomUUID();
                boutIds.put(rs.getObject(1,UUID.class),newId);
                target.update("INSERT INTO bout_rules(id,discipline_id,name,parameters) VALUES (?,?,?,?::jsonb)",newId,disciplineIds.get(rs.getObject(2,UUID.class)),rs.getString(3),rs.getString(4));
            });
            from.query("SELECT discipline_id,name,sex::text,age_min,age_max,rank_min::text,rank_max::text,weight_min,weight_max,bout_rules_id FROM category_rules WHERE enabled", rs -> {
                target.update("""
                    INSERT INTO category_rules(id,discipline_id,name,sex,age_min,age_max,rank_min,rank_max,weight_min,weight_max,bout_rules_id)
                    VALUES (?,?,?,?::sex,?,?,?::technical_rank,?::technical_rank,?,?,?)
                    """,UUID.randomUUID(),disciplineIds.get(rs.getObject(1,UUID.class)),rs.getString(2),rs.getString(3),rs.getInt(4),rs.getInt(5),rs.getString(6),rs.getString(7),rs.getBigDecimal(8),rs.getBigDecimal(9),boutIds.get(rs.getObject(10,UUID.class)));
            });
        }
    }
    private Tournament requireReady(UUID id) {
        Tournament t = get(id);
        if (!t.databaseState().equals("READY")) throw ApiException.conflict("Tournament database is not ready");
        if (t.status().equals("ARCHIVED")) throw ApiException.conflict("Restore archived tournament before opening it");
        return t;
    }
    public synchronized Tournament open(UUID id) {
        Tournament t = requireReady(id);
        if (id.equals(activeId) && activePool != null) return t;
        HikariDataSource candidate = db.migratedPool(t.databaseName(), "tournament");
        try {
            JdbcTemplate sessionDb = new JdbcTemplate(candidate);
            sessionDb.update("UPDATE access_sessions SET revoked_at=now() WHERE revoked_at IS NULL");
            sessionDb.update("UPDATE mats SET controller_session_id=NULL WHERE controller_session_id IS NOT NULL");
            // A single statement persists the active pointer and first activation.
            db.system().update("""
                    WITH activated AS (UPDATE tournaments SET status='ACTIVE' WHERE id=? AND status='DRAFT')
                    INSERT INTO system_settings(key,value) VALUES ('active_tournament_id', to_jsonb(?::text))
                    ON CONFLICT(key) DO UPDATE SET value=excluded.value
                    """, id, id.toString());
        } catch (RuntimeException e) { candidate.close(); throw e; }
        HikariDataSource old = activePool;
        activePool = candidate; activeId = id; activationId = UUID.randomUUID();
        if (old != null) old.close();
        return get(id);
    }
    public synchronized void closeActive() {
        db.system().update("DELETE FROM system_settings WHERE key='active_tournament_id'");
        if (activePool != null) activePool.close();
        activePool = null; activeId = null; activationId = UUID.randomUUID();
    }
    public synchronized List<Discipline> disciplines() {
        db.ensureLock();
        if (activePool == null) throw ApiException.conflict("No active tournament");
        return new JdbcTemplate(activePool).query("SELECT id,code,name,participant_type::text,enabled FROM disciplines ORDER BY code", (rs,i) ->
                new Discipline(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBoolean(5)));
    }
    // Keep the active pool open for the entire registry operation. Explicit ID prevents
    // a stale client request from writing to a newly selected tournament.
    synchronized <T> T withActive(UUID expectedId, boolean write,
            java.util.function.BiFunction<JdbcTemplate, Tournament, T> operation) {
        db.ensureLock();
        if (activePool == null || !Objects.equals(expectedId, activeId))
            throw ApiException.conflict("Requested tournament is not active");
        Tournament tournament = get(activeId);
        if (write && !"ACTIVE".equals(tournament.status()))
            throw ApiException.conflict("Tournament is read-only");
        return operation.apply(new JdbcTemplate(activePool), tournament);
    }
    @PreDestroy synchronized void shutdown() { if (activePool != null) activePool.close(); }
}

