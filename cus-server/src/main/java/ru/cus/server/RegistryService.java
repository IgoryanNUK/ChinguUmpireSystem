package ru.cus.server;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.Objects;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.List;
import java.util.UUID;

@Service
public class RegistryService {
    public enum Sex { MALE, FEMALE }
    public enum MedicalStatus { UNKNOWN, ADMITTED, NOT_ADMITTED }
    public enum AthleteStatus { ACTIVE, NO_SHOW, DISQUALIFIED, WITHDRAWN }
    public enum EntryStatus { REGISTERED, ADMITTED, NO_SHOW, DISQUALIFIED, WITHDRAWN }

    public record ClubInput(String name, String shortName, String region) {}
    public record Club(UUID id, String name, String shortName, String region) {}
    public record CoachInput(String lastName, String firstName, String middleName) {}
    public record Coach(UUID id, String lastName, String firstName, String middleName) {}
    public record AthleteInput(String lastName, String firstName, String middleName,
            LocalDate birthDate, Sex sex, TechnicalRank technicalRank, String sportRank,
            BigDecimal declaredWeight, BigDecimal measuredWeight, UUID clubId, UUID coachId,
            MedicalStatus medicalStatus, AthleteStatus status) {}
    public record Athlete(UUID id, String lastName, String firstName, String middleName,
            LocalDate birthDate, int age, Sex sex, TechnicalRank technicalRank, String sportRank,
            BigDecimal declaredWeight, BigDecimal measuredWeight, UUID clubId, UUID coachId,
            MedicalStatus medicalStatus, AthleteStatus status, OffsetDateTime createdAt,
            OffsetDateTime updatedAt, String clubName, String coachName) {}
    public record EntryInput(UUID athleteId, UUID disciplineId, EntryStatus status) {}
    public record EntryUpdate(EntryStatus status) {}
    public record Entry(UUID id, UUID athleteId, UUID disciplineId, EntryStatus status) {}

    private static final String CLUB = "SELECT id,name,short_name,region FROM clubs";
    private static final RowMapper<Club> CLUB_ROW = (r,i) -> new Club(r.getObject(1,UUID.class), r.getString(2),r.getString(3),r.getString(4));
    private static final String COACH = "SELECT id,last_name,first_name,middle_name FROM coaches";
    private static final RowMapper<Coach> COACH_ROW = (r,i) -> new Coach(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4));
    private static final String ATHLETE = """
            SELECT a.id,a.last_name,a.first_name,a.middle_name,a.birth_date,a.sex::text,
                   a.technical_rank::text,a.sport_rank,a.declared_weight,a.measured_weight,
                   a.club_id,a.coach_id,a.medical_status::text,a.status::text,a.created_at,a.updated_at,
                   c.name, CASE WHEN t.id IS NULL THEN NULL ELSE concat_ws(' ',t.last_name,t.first_name,t.middle_name) END
            FROM athletes a JOIN clubs c ON c.id=a.club_id LEFT JOIN coaches t ON t.id=a.coach_id
            """;
    private static RowMapper<Athlete> athleteRow(LocalDate date) {
        return (r,i) -> new Athlete(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),
                r.getObject(5,LocalDate.class), Period.between(r.getObject(5,LocalDate.class),date).getYears(),
                Sex.valueOf(r.getString(6)),TechnicalRank.valueOf(r.getString(7)),r.getString(8),r.getBigDecimal(9),r.getBigDecimal(10),
                r.getObject(11,UUID.class),r.getObject(12,UUID.class),MedicalStatus.valueOf(r.getString(13)),AthleteStatus.valueOf(r.getString(14)),
                r.getObject(15,OffsetDateTime.class),r.getObject(16,OffsetDateTime.class),r.getString(17),r.getString(18));
    }
    private static final String ENTRY = "SELECT id,athlete_id,discipline_id,status::text FROM entries";
    private static final RowMapper<Entry> ENTRY_ROW = (r,i) -> new Entry(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getObject(3,UUID.class),EntryStatus.valueOf(r.getString(4)));

    public List<Club> clubs(JdbcTemplate db) { return db.query(CLUB+" ORDER BY name,id",CLUB_ROW); }
    public Club club(JdbcTemplate db, UUID id) { return one(db.query(CLUB+" WHERE id=?",CLUB_ROW,id),"Club"); }
    public Club saveClub(JdbcTemplate db, UUID id, ClubInput input) {
        required(input,"body");
        String name = requiredText(input.name(),"name"), shortName = optionalText(input.shortName()), region = optionalText(input.region());
        if (id == null) {
            id = UUID.randomUUID();
            db.update("INSERT INTO clubs(id,name,short_name,region) VALUES (?,?,?,?)",id,name,shortName,region);
        } else changed(db.update("UPDATE clubs SET name=?,short_name=?,region=? WHERE id=?",name,shortName,region,id),"Club");
        return club(db,id);
    }
    public void deleteClub(JdbcTemplate db, UUID id) { changed(db.update("DELETE FROM clubs WHERE id=?",id),"Club"); }

    public List<Coach> coaches(JdbcTemplate db) { return db.query(COACH+" ORDER BY last_name,first_name,middle_name,id",COACH_ROW); }
    public Coach coach(JdbcTemplate db, UUID id) { return one(db.query(COACH+" WHERE id=?",COACH_ROW,id),"Coach"); }
    public Coach saveCoach(JdbcTemplate db, UUID id, CoachInput input) {
        required(input,"body");
        String last = requiredText(input.lastName(),"lastName"), first = requiredText(input.firstName(),"firstName"), middle = optionalText(input.middleName());
        if (id == null) {
            id = UUID.randomUUID();
            db.update("INSERT INTO coaches(id,last_name,first_name,middle_name) VALUES (?,?,?,?)",id,last,first,middle);
        } else changed(db.update("UPDATE coaches SET last_name=?,first_name=?,middle_name=? WHERE id=?",last,first,middle,id),"Coach");
        return coach(db,id);
    }
    public void deleteCoach(JdbcTemplate db, UUID id) { changed(db.update("DELETE FROM coaches WHERE id=?",id),"Coach"); }

    public List<Athlete> athletes(JdbcTemplate db, LocalDate date, UUID clubId) {
        String order = " ORDER BY a.last_name,a.first_name,a.middle_name,a.id";
        return clubId == null ? db.query(ATHLETE+order,athleteRow(date)) : db.query(ATHLETE+" WHERE a.club_id=?"+order,athleteRow(date),clubId);
    }
    public Athlete athlete(JdbcTemplate db, LocalDate date, UUID id) {
        return one(db.query(ATHLETE+" WHERE a.id=?",athleteRow(date),id),"Athlete");
    }
    public Athlete saveAthlete(JdbcTemplate db, LocalDate date, UUID id, AthleteInput input) {
        AthleteInput a = validateAthlete(input,date,id == null);
        if (id == null) {
            id = UUID.randomUUID();
            db.update("""
                    INSERT INTO athletes(id,last_name,first_name,middle_name,birth_date,sex,technical_rank,sport_rank,
                        declared_weight,measured_weight,club_id,coach_id,medical_status,status)
                    VALUES (?,?,?,?,?,?::sex,?::technical_rank,?,?,?,?,?,?::medical_status,?::athlete_status)
                    """,id,a.lastName(),a.firstName(),a.middleName(),a.birthDate(),a.sex().name(),a.technicalRank().name(),a.sportRank(),
                    a.declaredWeight(),a.measuredWeight(),a.clubId(),a.coachId(),a.medicalStatus().name(),a.status().name());
        } else changed(db.update("""
                    UPDATE athletes SET last_name=?,first_name=?,middle_name=?,birth_date=?,sex=?::sex,technical_rank=?::technical_rank,
                        sport_rank=?,declared_weight=?,measured_weight=?,club_id=?,coach_id=?,medical_status=?::medical_status,status=?::athlete_status
                    WHERE id=?
                    """,a.lastName(),a.firstName(),a.middleName(),a.birthDate(),a.sex().name(),a.technicalRank().name(),a.sportRank(),
                    a.declaredWeight(),a.measuredWeight(),a.clubId(),a.coachId(),a.medicalStatus().name(),a.status().name(),id),"Athlete");
        return athlete(db,date,id);
    }
    public void deleteAthlete(JdbcTemplate db, UUID id) {
        var tx = new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource())));
        tx.executeWithoutResult(status -> {
            // Lock the athlete and entries before checking immutable history. Foreign keys
            // remain the final guard against concurrent references; any failure rolls back all deletes.
            one(db.query("SELECT id FROM athletes WHERE id=? FOR UPDATE",(r,i)->r.getObject(1,UUID.class),id),"Athlete");
            db.query("SELECT id FROM entries WHERE athlete_id=? ORDER BY id FOR UPDATE",(r,i)->r.getObject(1,UUID.class),id);
            if(Boolean.TRUE.equals(db.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM category_revision_members m JOIN entries e ON e.id=m.entry_id WHERE e.athlete_id=?)
                    OR EXISTS(SELECT 1 FROM match_attempts m JOIN entries e ON e.id=m.red_entry_id OR e.id=m.blue_entry_id WHERE e.athlete_id=?)
                    """,Boolean.class,id,id)))
                throw ApiException.conflict("Athlete has approved category or match history; use withdrawal instead");
            db.update("DELETE FROM category_members WHERE entry_id IN (SELECT id FROM entries WHERE athlete_id=?)",id);
            db.update("DELETE FROM entries WHERE athlete_id=?",id);
            changed(db.update("DELETE FROM athletes WHERE id=?",id),"Athlete");
        });
    }

    public List<Entry> entries(JdbcTemplate db, UUID athleteId, UUID disciplineId) {
        String order = " ORDER BY athlete_id,discipline_id,id";
        if (athleteId != null && disciplineId != null) return db.query(ENTRY+" WHERE athlete_id=? AND discipline_id=?"+order,ENTRY_ROW,athleteId,disciplineId);
        if (athleteId != null) return db.query(ENTRY+" WHERE athlete_id=?"+order,ENTRY_ROW,athleteId);
        if (disciplineId != null) return db.query(ENTRY+" WHERE discipline_id=?"+order,ENTRY_ROW,disciplineId);
        return db.query(ENTRY+order,ENTRY_ROW);
    }
    public Entry entry(JdbcTemplate db, UUID id) { return one(db.query(ENTRY+" WHERE id=?",ENTRY_ROW,id),"Entry"); }
    public Entry createEntry(JdbcTemplate db, EntryInput input) {
        required(input,"body"); required(input.athleteId(),"athleteId"); required(input.disciplineId(),"disciplineId");
        UUID id = UUID.randomUUID();
        EntryStatus status = input.status() == null ? EntryStatus.REGISTERED : input.status();
        int n = db.update("""
                INSERT INTO entries(id,athlete_id,discipline_id,status)
                SELECT ?,?,id,?::entry_status FROM disciplines WHERE id=? AND enabled AND participant_type='INDIVIDUAL'
                """,id,input.athleteId(),status.name(),input.disciplineId());
        if (n == 0) throw ApiException.bad("Discipline must be enabled and individual");
        return entry(db,id);
    }
    public Entry updateEntry(JdbcTemplate db, UUID id, EntryUpdate input) {
        required(input,"body"); required(input.status(),"status");
        changed(db.update("UPDATE entries SET status=?::entry_status WHERE id=?",input.status().name(),id),"Entry");
        return entry(db,id);
    }
    public void deleteEntry(JdbcTemplate db, UUID id) { changed(db.update("DELETE FROM entries WHERE id=?",id),"Entry"); }

    public List<TournamentService.Discipline> disciplines(JdbcTemplate db) {
        return db.query("SELECT id,code,name,participant_type::text,enabled FROM disciplines ORDER BY code",(r,i)->
                new TournamentService.Discipline(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),r.getBoolean(5)));
    }

    static AthleteInput validateAthlete(AthleteInput a, LocalDate date, boolean create) {
        required(a,"body"); required(a.birthDate(),"birthDate"); required(a.sex(),"sex"); required(a.technicalRank(),"technicalRank"); required(a.clubId(),"clubId");
        if (a.birthDate().isAfter(date)) throw ApiException.bad("birthDate cannot be after ageReferenceDate");
        MedicalStatus medical = a.medicalStatus(); AthleteStatus status = a.status();
        if (create) { if (medical == null) medical = MedicalStatus.UNKNOWN; if (status == null) status = AthleteStatus.ACTIVE; }
        else { required(medical,"medicalStatus"); required(status,"status"); }
        return new AthleteInput(requiredText(a.lastName(),"lastName"),requiredText(a.firstName(),"firstName"),optionalText(a.middleName()),
                a.birthDate(),a.sex(),a.technicalRank(),optionalText(a.sportRank()),weight(a.declaredWeight()),weight(a.measuredWeight()),a.clubId(),a.coachId(),medical,status);
    }
    static BigDecimal weight(BigDecimal value) {
        if (value == null) return null;
        if (value.signum() <= 0 || value.compareTo(new BigDecimal("999.999")) > 0 || value.stripTrailingZeros().scale() > 3)
            throw ApiException.bad("Weight must be 0.001..999.999 kg with at most 3 decimal places");
        return value.setScale(3);
    }
    private static String requiredText(String value, String field) {
        String cleaned = optionalText(value);
        if (cleaned == null) throw ApiException.bad(field+" is required");
        return cleaned;
    }
    private static String optionalText(String value) {
        if (value == null || value.isBlank()) return null;
        String cleaned = value.strip();
        if (cleaned.indexOf('\0') >= 0) throw ApiException.bad("Text contains an invalid character");
        return cleaned;
    }
    private static void required(Object value, String name) { if (value == null) throw ApiException.bad(name+" is required"); }
    private static <T> T one(List<T> rows,String entity) {
        return rows.stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,entity+" not found"));
    }
    private static void changed(int n,String entity) { if (n == 0) throw new ApiException(HttpStatus.NOT_FOUND,entity+" not found"); }
}

