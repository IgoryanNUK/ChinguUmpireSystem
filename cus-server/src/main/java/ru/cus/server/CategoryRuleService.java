package ru.cus.server;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static ru.cus.server.RegistryService.*;
import static ru.cus.server.CategoryRuleEngine.*;

@Service
public class CategoryRuleService {
    private final RegistryService registry;
    CategoryRuleService(RegistryService registry) { this.registry=registry; }
    public record RuleSet(List<RuleInput> rules) {}
    public record SparringParameters(Integer roundCount,Integer roundDurationSeconds,Integer breakDurationSeconds) {}
    public record BoutInput(String name,SparringParameters parameters) {}
    public record BoutRule(UUID id,UUID disciplineId,String name,SparringParameters parameters) {}
    public record Member(UUID entryId,Athlete athlete, BigDecimal effectiveWeight) {}
    public record Group(Rule rule,List<Member> members,boolean single) {}
    public record Unassigned(UUID disciplineId,Member member,String reason,List<UUID> matchingRuleIds) {}
    public record Excluded(UUID disciplineId,Member member,String reason) {}
    public record Preview(int totalEntries,int assigned,int singleCategories,List<Group> categories,
                          List<Unassigned> unassigned,List<Excluded> excluded) {}
    private static final String RULE_SELECT="SELECT id,discipline_id,name,sex::text,age_min,age_max,rank_min::text,rank_max::text,weight_min,weight_max,bout_rules_id,enabled FROM category_rules";
    private static final RowMapper<Rule> RULE_ROW=(r,i)->new Rule(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),Sex.valueOf(r.getString(4)),r.getInt(5),r.getInt(6),TechnicalRank.valueOf(r.getString(7)),TechnicalRank.valueOf(r.getString(8)),r.getBigDecimal(9),r.getBigDecimal(10),r.getObject(11,UUID.class),r.getBoolean(12));
    private static final String BOUT_SELECT="SELECT id,discipline_id,name,(parameters->>'roundCount')::int,(parameters->>'roundDurationSeconds')::int,(parameters->>'breakDurationSeconds')::int FROM bout_rules";
    private static final RowMapper<BoutRule> BOUT_ROW=(r,i)->new BoutRule(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),new SparringParameters(r.getObject(4,Integer.class),r.getObject(5,Integer.class),r.getObject(6,Integer.class)));
    private static TransactionTemplate tx(JdbcTemplate db) { return new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource()))); }
    private TournamentService.Discipline discipline(JdbcTemplate db,UUID id,boolean writable) {
        var d=registry.disciplines(db).stream().filter(x->x.id().equals(id)).findFirst().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Discipline not found"));
        if(writable && (!d.enabled() || !"INDIVIDUAL".equals(d.participantType()) || !Set.of("TUL","SPARRING").contains(d.code()))) throw ApiException.bad("Discipline must be enabled and supported");
        return d;
    }
    public List<Rule> rules(JdbcTemplate db,UUID disciplineId,boolean includeRetired) {
        if(disciplineId!=null) discipline(db,disciplineId,false);
        String sql=RULE_SELECT+" WHERE "+(includeRetired?"true":"enabled")+(disciplineId==null?"":" AND discipline_id=?")+" ORDER BY discipline_id,sex,age_min,technical_rank_level(rank_min),weight_min NULLS FIRST,weight_max NULLS LAST,name,id";
        return disciplineId==null?db.query(sql,RULE_ROW):db.query(sql,RULE_ROW,disciplineId);
    }
    public List<BoutRule> boutRules(JdbcTemplate db,UUID disciplineId) {
        if(disciplineId!=null) discipline(db,disciplineId,false);
        return disciplineId==null?db.query(BOUT_SELECT+" ORDER BY name,id",BOUT_ROW):db.query(BOUT_SELECT+" WHERE discipline_id=? ORDER BY name,id",BOUT_ROW,disciplineId);
    }
    static SparringParameters validateParameters(SparringParameters p) {
        if(p==null || p.roundCount()==null || p.roundCount()<1 || p.roundCount()>20 || p.roundDurationSeconds()==null || p.roundDurationSeconds()<1 || p.roundDurationSeconds()>3600 || (p.breakDurationSeconds()!=null && (p.breakDurationSeconds()<0 || p.breakDurationSeconds()>3600))) throw ApiException.bad("Invalid sparring parameters");
        return p;
    }
    public BoutRule createBout(JdbcTemplate db,UUID disciplineId,BoutInput input) {
        if(!"SPARRING".equals(discipline(db,disciplineId,true).code())) throw ApiException.bad("Only sparring bout parameters are supported in this stage");
        if(input==null || input.name()==null || input.name().isBlank() || input.name().length()>300 || input.name().indexOf('\0')>=0) throw ApiException.bad("Invalid bout rule name");
        var p=validateParameters(input.parameters());
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO bout_rules(id,discipline_id,name,parameters) VALUES (?,?,?,jsonb_strip_nulls(jsonb_build_object('roundCount',?::int,'roundDurationSeconds',?::int,'breakDurationSeconds',?::int)))",id,disciplineId,input.name().strip(),p.roundCount(),p.roundDurationSeconds(),p.breakDurationSeconds());
        return new BoutRule(id,disciplineId,input.name().strip(),p);
    }
    public List<Rule> replace(JdbcTemplate db,UUID disciplineId,RuleSet set) {
        var d=discipline(db,disciplineId,true);
        if(set==null) throw ApiException.bad("Body required");
        var validated=validateSet(set.rules(),d.code());
        var validBoutIds=new HashSet<>(boutRules(db,disciplineId).stream().map(BoutRule::id).toList());
        for(var r:validated) if(r.boutRulesId()!=null && (!"SPARRING".equals(d.code()) || !validBoutIds.contains(r.boutRulesId()))) throw ApiException.bad("Invalid boutRulesId: "+r.name());
        return Objects.requireNonNull(tx(db).execute(status->{
            // Old IDs remain usable as immutable references. A new complete active set is published atomically.
            db.update("UPDATE category_rules SET enabled=false WHERE discipline_id=? AND enabled",disciplineId);
            for(var r:validated) db.update("""
                INSERT INTO category_rules(id,discipline_id,name,sex,age_min,age_max,rank_min,rank_max,weight_min,weight_max,bout_rules_id)
                VALUES (?,?,?,?::sex,?,?,?::technical_rank,?::technical_rank,?,?,?)
                """,UUID.randomUUID(),disciplineId,r.name(),r.sex().name(),r.ageMin(),r.ageMax(),r.rankMin().name(),r.rankMax().name(),r.weightMin(),r.weightMax(),r.boutRulesId());
            return rules(db,disciplineId,false);
        }));
    }
    public Preview preview(JdbcTemplate db,LocalDate date,UUID disciplineId) {
        if(disciplineId!=null) discipline(db,disciplineId,false);
        return distribute(registry.athletes(db,date,null),registry.entries(db,null,disciplineId),registry.disciplines(db),rules(db,disciplineId,false));
    }
    static Preview distribute(List<Athlete> athletes,List<Entry> entries,List<TournamentService.Discipline> disciplines,List<Rule> rules) {
        Map<UUID,Athlete> people=new HashMap<>(); athletes.forEach(a->people.put(a.id(),a));
        Map<UUID,TournamentService.Discipline> ds=new HashMap<>(); disciplines.forEach(d->ds.put(d.id(),d));
        Map<UUID,List<Rule>> byDiscipline=new HashMap<>();
        rules.stream().filter(Rule::enabled).forEach(r->byDiscipline.computeIfAbsent(r.disciplineId(),k->new ArrayList<>()).add(r));
        Map<UUID,List<Member>> groups=new HashMap<>();
        List<Unassigned> unassigned=new ArrayList<>(); List<Excluded> excluded=new ArrayList<>();
        for(Entry e:entries) {
            Athlete a=Objects.requireNonNull(people.get(e.athleteId()));
            var d=Objects.requireNonNull(ds.get(e.disciplineId()));
            boolean sparring="SPARRING".equals(d.code());
            BigDecimal weight=sparring?(a.measuredWeight()!=null?a.measuredWeight():a.declaredWeight()):null;
            Member m=new Member(e.id(),a,weight);
            String exclusion=a.status()!=AthleteStatus.ACTIVE?"ATHLETE_"+a.status():
                e.status()!=EntryStatus.REGISTERED && e.status()!=EntryStatus.ADMITTED?"ENTRY_"+e.status():
                a.medicalStatus()==MedicalStatus.NOT_ADMITTED?"MEDICAL_NOT_ADMITTED":!d.enabled()?"DISCIPLINE_DISABLED":null;
            if(exclusion!=null) { excluded.add(new Excluded(e.disciplineId(),m,exclusion)); continue; }
            String reason=null; List<UUID> found=List.of();
            if(!sparring && !"TUL".equals(d.code())) reason="UNSUPPORTED_DISCIPLINE";
            else if(sparring && weight==null) reason="MISSING_WEIGHT";
            else {
                var candidates=byDiscipline.getOrDefault(e.disciplineId(),List.of());
                found=candidates.stream().filter(r->matches(r.input(),a.sex(),a.age(),a.technicalRank(),weight,sparring)).map(Rule::id).toList();
                if(found.size()==1) { groups.computeIfAbsent(found.getFirst(),k->new ArrayList<>()).add(m); continue; }
                reason=found.isEmpty()?(candidates.isEmpty()?"NO_RULES":"NO_MATCH"):"AMBIGUOUS_RULES";
            }
            unassigned.add(new Unassigned(e.disciplineId(),m,reason,found));
        }
        List<Group> result=new ArrayList<>();
        for(Rule r:rules) { var members=groups.get(r.id()); if(members!=null) result.add(new Group(r,List.copyOf(members),members.size()==1)); }
        int assigned=result.stream().mapToInt(g->g.members().size()).sum();
        return new Preview(entries.size(),assigned,(int)result.stream().filter(Group::single).count(),List.copyOf(result),List.copyOf(unassigned),List.copyOf(excluded));
    }
}
