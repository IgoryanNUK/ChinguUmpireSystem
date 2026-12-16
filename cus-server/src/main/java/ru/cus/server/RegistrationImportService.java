package ru.cus.server;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import static ru.cus.server.RegistryService.*;

/** File-independent import. All persisted records use the existing registry service. */
@Service
public class RegistrationImportService {
    private static final int MAX_ROWS = 1000;
    private static final UUID VALIDATION_CLUB = new UUID(0, 0);
    private final RegistryService registry;
    RegistrationImportService(RegistryService registry) { this.registry = registry; }

    public record Batch(List<Row> athletes) {}
    public record Row(String lastName, String firstName, String middleName, LocalDate birthDate,
                      Sex sex, TechnicalRank technicalRank, String sportRank, BigDecimal declaredWeight,
                      MedicalStatus medicalStatus, String club, UUID clubId, CoachInput coach, UUID coachId,
                      List<String> disciplines) {}
    public record Issue(String code, String message) {}
    public record RowCheck(int row, List<Issue> issues, List<UUID> existingAthleteIds,
                           UUID resolvedClubId, UUID resolvedCoachId) {}
    public record Preview(int total, int valid, int invalid, List<RowCheck> rows) {}
    public record ImportedRow(int row, UUID athleteId, List<UUID> entryIds) {}
    public record CommitResult(boolean committed, Preview preview, List<ImportedRow> imported) {}
    record Snapshot(List<Club> clubs, List<Coach> coaches, List<Athlete> athletes,
                    List<TournamentService.Discipline> disciplines) {}
    record Prepared(int row, AthleteInput input, String clubName, CoachInput coach,
                    UUID clubId, UUID coachId, List<UUID> disciplineIds) {}
    record Plan(Preview preview, List<Prepared> prepared) {}
    record PersonKey(String last, String first, String middle, LocalDate date) {}
    record CoachKey(String last, String first, String middle) {}

    public Preview preview(JdbcTemplate db, LocalDate date, Batch batch) {
        return plan(batch, date, snapshot(db,date)).preview();
    }

    public CommitResult commit(JdbcTemplate db, LocalDate date, Batch batch) {
        // Transaction manager must bind the same DataSource used by RegistryService.
        var tx = new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource())));
        return Objects.requireNonNull(tx.execute(status -> {
            Plan plan = plan(batch,date,snapshot(db,date)); // Never trust a previous preview.
            if (plan.preview().invalid() != 0) return new CommitResult(false,plan.preview(),List.of());
            Map<String,UUID> newClubs = new HashMap<>();
            Map<CoachKey,UUID> newCoaches = new HashMap<>();
            List<ImportedRow> imported = new ArrayList<>();
            for (Prepared p : plan.prepared()) {
                UUID clubId = p.clubId();
                if (clubId == null) clubId = newClubs.computeIfAbsent(key(p.clubName()),
                        k -> registry.saveClub(db,null,new ClubInput(p.clubName(),null,null)).id());
                UUID coachId = p.coachId();
                if (coachId == null && p.coach() != null) coachId = newCoaches.computeIfAbsent(coachKey(p.coach()),
                        k -> registry.saveCoach(db,null,p.coach()).id());
                AthleteInput a = p.input();
                UUID athleteId = registry.saveAthlete(db,date,null,new AthleteInput(a.lastName(),a.firstName(),a.middleName(),
                        a.birthDate(),a.sex(),a.technicalRank(),a.sportRank(),a.declaredWeight(),null,clubId,coachId,
                        a.medicalStatus(),AthleteStatus.ACTIVE)).id();
                List<UUID> entries = new ArrayList<>();
                for (UUID disciplineId : p.disciplineIds())
                    entries.add(registry.createEntry(db,new EntryInput(athleteId,disciplineId,EntryStatus.REGISTERED)).id());
                imported.add(new ImportedRow(p.row(),athleteId,List.copyOf(entries)));
            }
            return new CommitResult(true,plan.preview(),List.copyOf(imported));
        }));
    }
    private Snapshot snapshot(JdbcTemplate db, LocalDate date) {
        return new Snapshot(registry.clubs(db),registry.coaches(db),registry.athletes(db,date,null),registry.disciplines(db));
    }

    static Plan plan(Batch batch, LocalDate date, Snapshot snapshot) {
        if (batch == null || batch.athletes() == null || batch.athletes().isEmpty() || batch.athletes().size() > MAX_ROWS)
            throw ApiException.bad("athletes must contain 1.."+MAX_ROWS+" rows");
        Map<String,List<Club>> clubs = group(snapshot.clubs(), c -> key(c.name()));
        Map<CoachKey,List<Coach>> coaches = group(snapshot.coaches(), c -> coachKey(new CoachInput(c.lastName(),c.firstName(),c.middleName())));
        Map<PersonKey,List<Athlete>> existing = group(snapshot.athletes(),a -> personKey(a.lastName(),a.firstName(),a.middleName(),a.birthDate()));
        Map<PersonKey,Integer> counts = new HashMap<>();
        for (Row r : batch.athletes()) if (r != null)
            counts.merge(personKey(r.lastName(),r.firstName(),r.middleName(),r.birthDate()),1,Integer::sum);
        Map<String,TournamentService.Discipline> disciplines = new HashMap<>();
        for (var d : snapshot.disciplines()) if (d.enabled() && "INDIVIDUAL".equals(d.participantType())) disciplines.put(d.code(),d);
        List<RowCheck> checks = new ArrayList<>();
        List<Prepared> prepared = new ArrayList<>();
        for (int i=0;i<batch.athletes().size();i++) {
            int number = i+1;
            Row r = batch.athletes().get(i);
            List<Issue> issues = new ArrayList<>();
            if (r == null) { checks.add(new RowCheck(number,List.of(new Issue("INVALID_ROW","Row is null")),List.of(),null,null)); continue; }
            var person = personKey(r.lastName(),r.firstName(),r.middleName(),r.birthDate());
            List<UUID> existingIds = existing.getOrDefault(person,List.of()).stream().map(Athlete::id).toList();
            if (!existingIds.isEmpty()) issue(issues,"EXISTING_ATHLETE","An athlete with the same normalized name and birth date exists; review in registry");
            if (counts.get(person)>1) issue(issues,"DUPLICATE_IN_BATCH","The same normalized name and birth date appears more than once in this batch");
            AthleteInput input = null;
            try {
                input = RegistryService.validateAthlete(new AthleteInput(text(r.lastName()),text(r.firstName()),text(r.middleName()),
                        r.birthDate(),r.sex(),r.technicalRank(),text(r.sportRank()),r.declaredWeight(),null,VALIDATION_CLUB,null,r.medicalStatus(),null),date,true);
            } catch (ApiException e) { issue(issues,"INVALID_ATHLETE",e.getReason()); }
            UUID clubId = r.clubId(), coachId = r.coachId();
            String clubName = null; CoachInput coach = null;
            try {
                clubName = text(r.club());
                if (clubId != null) {
                    var match = snapshot.clubs().stream().filter(c -> c.id().equals(r.clubId())).findFirst().orElse(null);
                    if (match == null) issue(issues,"UNKNOWN_CLUB","clubId is not in this tournament");
                    else if (clubName != null && !key(match.name()).equals(key(clubName))) issue(issues,"CLUB_MISMATCH","club and clubId disagree");
                } else if (clubName == null) issue(issues,"CLUB_REQUIRED","club or clubId is required");
                else {
                    var matches = clubs.getOrDefault(key(clubName),List.of());
                    if (matches.size()>1) issue(issues,"AMBIGUOUS_CLUB","Several clubs have this name; choose clubId");
                    else if (matches.size()==1) clubId = matches.getFirst().id();
                }
                if (r.coach()!=null) {
                    coach = new CoachInput(text(r.coach().lastName()),text(r.coach().firstName()),text(r.coach().middleName()));
                    if (coach.lastName()==null || coach.firstName()==null) issue(issues,"INVALID_COACH","Coach lastName and firstName are required when supplying a coach name");
                }
                if (coachId!=null) {
                    var match = snapshot.coaches().stream().filter(c -> c.id().equals(r.coachId())).findFirst().orElse(null);
                    if (match==null) issue(issues,"UNKNOWN_COACH","coachId is not in this tournament");
                    else if (coach!=null && !coachKey(coach).equals(coachKey(new CoachInput(match.lastName(),match.firstName(),match.middleName())))) issue(issues,"COACH_MISMATCH","coach and coachId disagree");
                } else if (coach!=null) {
                    var matches=coaches.getOrDefault(coachKey(coach),List.of());
                    if (matches.size()>1) issue(issues,"AMBIGUOUS_COACH","Several coaches have this name; choose coachId");
                    else if (matches.size()==1) coachId=matches.getFirst().id();
                }
            } catch (ApiException e) { issue(issues,"INVALID_REPRESENTATION",e.getReason()); }
            List<UUID> ids = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            if (r.disciplines()==null || r.disciplines().isEmpty()) issue(issues,"DISCIPLINE_REQUIRED","At least one discipline is required");
            else for (String code : r.disciplines()) {
                String normalized = code==null ? "" : code.strip().toUpperCase(Locale.ROOT);
                var d = disciplines.get(normalized);
                if (d==null) issue(issues,"INVALID_DISCIPLINE","Unknown, disabled or non-individual discipline: "+normalized);
                else if (seen.add(normalized)) ids.add(d.id());
            }
            if (seen.contains("SPARRING") && r.declaredWeight()==null) issue(issues,"WEIGHT_REQUIRED","Declared weight is required for sparring");
            checks.add(new RowCheck(number,List.copyOf(issues),existingIds,clubId,coachId));
            if (issues.isEmpty()) prepared.add(new Prepared(number,input,clubName,coach,clubId,coachId,List.copyOf(ids)));
        }
        return new Plan(new Preview(checks.size(),prepared.size(),checks.size()-prepared.size(),List.copyOf(checks)),List.copyOf(prepared));
    }
    private static void issue(List<Issue> issues,String code,String message) { issues.add(new Issue(code,message)); }
    private static String text(String value) {
        if (value==null) return null;
        String s=value.replaceAll("(?U)\\s+"," ").strip();
        if (s.isEmpty()) return null;
        if (s.length()>256 || s.indexOf('\0')>=0) throw ApiException.bad("Text must be at most 256 characters and contain no NUL");
        return s;
    }
    private static String key(String value) { return value==null ? "" : value.replaceAll("(?U)\\s+"," ").strip().toLowerCase(Locale.ROOT); }
    private static PersonKey personKey(String l,String f,String m,LocalDate d) { return new PersonKey(key(l),key(f),key(m),d); }
    private static CoachKey coachKey(CoachInput c) { return new CoachKey(key(c.lastName()),key(c.firstName()),key(c.middleName())); }
    private static <K,V> Map<K,List<V>> group(List<V> list,Function<V,K> f) {
        Map<K,List<V>> map=new HashMap<>();
        for(V v:list) map.computeIfAbsent(f.apply(v),k->new ArrayList<>()).add(v);
        return map;
    }
}
