package ru.cus.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import static ru.cus.server.CategoryRuleEngine.*;
import static ru.cus.server.RegistryService.*;

@Service
public class TotalService {
    private final RegistryService registry;
    private final CategoryRuleService rules;
    private final ObjectMapper json;
    TotalService(RegistryService registry, CategoryRuleService rules,ObjectMapper json) { this.registry=registry;this.rules=rules;this.json=json; }
    public record Category(UUID id,UUID disciplineId,UUID sourceRuleId,RuleInput parameters,UUID approvedRevisionId,boolean autoFill,boolean archived,OffsetDateTime createdAt,OffsetDateTime updatedAt) {}
    public record CategoryInput(UUID disciplineId,RuleInput parameters,String overrideReason,List<UUID> entryIds) {
        public CategoryInput(UUID disciplineId,RuleInput parameters,String overrideReason){this(disciplineId,parameters,overrideReason,null);}
    }
    public record AssignmentInput(UUID categoryId,String overrideReason) {}
    public record MergeInput(List<UUID> sourceCategoryIds,RuleInput parameters,String overrideReason) {}
    public record ApprovalInput(String overrideReason) {}
    public record RenameInput(String name) {}
    public record BatchApprovalInput(List<UUID> categoryIds) {}
    public record Member(UUID entryId,Athlete athlete,EntryStatus entryStatus,BigDecimal effectiveWeight,UUID originalRuleId,String assignmentType,String overrideReason,List<String> warnings,String exclusion) {}
    public record CategoryView(Category category,List<Member> members,boolean single,boolean approved) {}
    public record Unassigned(UUID entryId,UUID disciplineId,Athlete athlete,UUID matchingRuleId,String reason,UUID originalRuleId) {}
    public record Total(List<CategoryView> categories,List<Unassigned> unassigned,List<CategoryRuleService.Excluded> excluded) {}
    public record Generation(int createdCategories,int assignedEntries,List<UUID> skippedEntryIds,Total total) {}
    public record RevisionMember(UUID entryId,UUID originalRuleId,String assignmentType,String overrideReason) {}
    public record Revision(UUID id,UUID categoryId,UUID disciplineId,int revisionNumber,JsonNode parameters,OffsetDateTime approvedAt,UUID approvedBy,String overrideReason,List<RevisionMember> members) {}
    private record Link(UUID entryId,UUID categoryId,UUID disciplineId,UUID originalRuleId,String type,String reason) {}
    private record Person(Entry entry,Athlete athlete,TournamentService.Discipline discipline) {}
    private static final String CAT="SELECT id,discipline_id,source_rule_id,name,sex::text,age_min,age_max,rank_min::text,rank_max::text,weight_min,weight_max,bout_rules_id,approved_revision_id,auto_fill,archived,created_at,updated_at FROM categories";
    private static final RowMapper<Category> CAT_ROW=(r,i)->new Category(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getObject(3,UUID.class),new RuleInput(r.getString(4),Sex.valueOf(r.getString(5)),r.getInt(6),r.getInt(7),TechnicalRank.valueOf(r.getString(8)),TechnicalRank.valueOf(r.getString(9)),r.getBigDecimal(10),r.getBigDecimal(11),r.getObject(12,UUID.class)),r.getObject(13,UUID.class),r.getBoolean(14),r.getBoolean(15),r.getObject(16,OffsetDateTime.class),r.getObject(17,OffsetDateTime.class));
    private static final String LINK="SELECT entry_id,category_id,discipline_id,original_rule_id,assignment_type::text,override_reason FROM category_members";
    private static final RowMapper<Link> LINK_ROW=(r,i)->new Link(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getObject(3,UUID.class),r.getObject(4,UUID.class),r.getString(5),r.getString(6));
    private static <T> T tx(JdbcTemplate db,Supplier<T> op) { return new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource()))).execute(s->op.get()); }
    private static <T> T one(List<T> list,String name) { if(list.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND,name+" not found");return list.getFirst(); }
    private static boolean sparring(TournamentService.Discipline d) { return "SPARRING".equals(d.code()); }
    private TournamentService.Discipline discipline(JdbcTemplate db,UUID id,boolean write) {
        if(id==null) throw ApiException.bad("disciplineId required");
        var d=registry.disciplines(db).stream().filter(x->x.id().equals(id)).findFirst().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Discipline not found"));
        if(write && (!d.enabled() || !"INDIVIDUAL".equals(d.participantType()) || !Set.of("TUL","SPARRING").contains(d.code()))) throw ApiException.bad("Discipline must be enabled and supported");
        return d;
    }
    private List<Category> categories(JdbcTemplate db,UUID disciplineId,boolean includeArchived) {
        String sql=CAT+" WHERE "+(includeArchived?"true":"NOT archived")+(disciplineId==null?"":" AND discipline_id=?")+" ORDER BY discipline_id,sex,age_min,technical_rank_level(rank_min),weight_min NULLS FIRST,name,id";
        return disciplineId==null?db.query(sql,CAT_ROW):db.query(sql,CAT_ROW,disciplineId);
    }
    private Category category(JdbcTemplate db,UUID id,boolean write) {
        if(id==null) throw ApiException.bad("categoryId required");
        var c=one(db.query(CAT+" WHERE id=?",CAT_ROW,id),"Category");
        if(write && c.archived()) throw ApiException.conflict("Category is archived");
        return c;
    }
    private Map<UUID,Link> links(JdbcTemplate db) {
        Map<UUID,Link> out=new HashMap<>(); db.query(LINK,LINK_ROW).forEach(l->out.put(l.entryId(),l));return out;
    }
    private Map<UUID,Person> people(JdbcTemplate db,LocalDate date) {
        Map<UUID,Athlete> a=new HashMap<>();registry.athletes(db,date,null).forEach(x->a.put(x.id(),x));
        Map<UUID,TournamentService.Discipline> d=new HashMap<>();registry.disciplines(db).forEach(x->d.put(x.id(),x));
        Map<UUID,Person> out=new LinkedHashMap<>();registry.entries(db,null,null).forEach(e->out.put(e.id(),new Person(e,a.get(e.athleteId()),d.get(e.disciplineId()))));return out;
    }
    private Person person(Map<UUID,Person> persons,UUID id) {
        Person p=persons.get(id);if(p==null) throw new ApiException(HttpStatus.NOT_FOUND,"Entry not found");return p;
    }
    private static String exclusion(Person p) {return TotalPolicy.exclusion(p.athlete(),p.entry(),p.discipline().enabled());}
    private static List<String> warnings(Category c,Person p) {return TotalPolicy.warnings(c.parameters(),p.athlete(),sparring(p.discipline()));}
    private static void requireEligible(Person p) { String e=exclusion(p);if(e!=null) throw ApiException.conflict("Entry is excluded: "+e); }
    private RuleInput validate(JdbcTemplate db,UUID disciplineId,RuleInput input) {
        var d=discipline(db,disciplineId,true);var r=CategoryRuleEngine.validate(input,d.code());
        if(r.boutRulesId()!=null && (!sparring(d) || rules.boutRules(db,disciplineId).stream().noneMatch(b->b.id().equals(r.boutRulesId())))) throw ApiException.bad("Invalid boutRulesId");
        return new RuleInput(CategoryDisplay.title(d.code(),r.sex().name(),r.ageMin(),r.ageMax(),r.rankMin().name(),r.rankMax().name(),r.weightMin(),r.weightMax()),r.sex(),r.ageMin(),r.ageMax(),r.rankMin(),r.rankMax(),r.weightMin(),r.weightMax(),r.boutRulesId());
    }
    private UUID insert(JdbcTemplate db,UUID d,RuleInput r,UUID source,boolean auto) {
        UUID id=UUID.randomUUID();db.update("""
            INSERT INTO categories(id,discipline_id,source_rule_id,name,sex,age_min,age_max,rank_min,rank_max,weight_min,weight_max,bout_rules_id,auto_fill)
            VALUES (?,?,?,?,?::sex,?,?,?::technical_rank,?::technical_rank,?,?,?,?)
            """,id,d,source,r.name(),r.sex().name(),r.ageMin(),r.ageMax(),r.rankMin().name(),r.rankMax().name(),r.weightMin(),r.weightMax(),r.boutRulesId(),auto);return id;
    }
    private void update(JdbcTemplate db,UUID id,RuleInput r) {
        db.update("""
            UPDATE categories SET name=?,sex=?::sex,age_min=?,age_max=?,rank_min=?::technical_rank,rank_max=?::technical_rank,weight_min=?,weight_max=?,bout_rules_id=?,auto_fill=false,approved_revision_id=NULL,updated_at=now() WHERE id=?
            """,r.name(),r.sex().name(),r.ageMin(),r.ageMax(),r.rankMin().name(),r.rankMax().name(),r.weightMin(),r.weightMax(),r.boutRulesId(),id);
    }
    private static void freeze(JdbcTemplate db,UUID id) { if(id!=null) db.update("UPDATE categories SET auto_fill=false,updated_at=now() WHERE id=?",id); }
    private static void link(JdbcTemplate db,Person p,UUID categoryId,UUID original,String type,String reason) {
        db.update("""
            INSERT INTO category_members(entry_id,discipline_id,category_id,original_rule_id,assignment_type,override_reason)
            VALUES (?,?,?,?,?::assignment_type,?) ON CONFLICT(entry_id) DO UPDATE SET category_id=EXCLUDED.category_id,
            assignment_type=EXCLUDED.assignment_type,override_reason=EXCLUDED.override_reason,assigned_at=now()
            """,p.entry().id(),p.entry().disciplineId(),categoryId,original,type,reason);
    }
    private static Map<UUID,UUID> matches(CategoryRuleService.Preview preview) {
        Map<UUID,UUID> out=new HashMap<>();preview.categories().forEach(g->g.members().forEach(m->out.put(m.entryId(),g.rule().id())));return out;
    }
    private CategoryView view(Category c,Map<UUID,Person> persons,Map<UUID,Link> links) {
        List<Member> ms=new ArrayList<>();
        for(Person p:persons.values()) { Link l=links.get(p.entry().id());if(l==null || !c.id().equals(l.categoryId())) continue;
            ms.add(new Member(p.entry().id(),p.athlete(),p.entry().status(),sparring(p.discipline())?TotalPolicy.effectiveWeight(p.athlete()):null,l.originalRuleId(),l.type(),l.reason(),warnings(c,p),exclusion(p)));
        }
        return new CategoryView(c,List.copyOf(ms),ms.size()==1,c.approvedRevisionId()!=null);
    }
    public Total total(JdbcTemplate db,LocalDate date,UUID disciplineId,boolean includeArchived) {
        return totalFiltered(db,date,TotalFilter.forDiscipline(disciplineId),includeArchived);
    }
    public Total totalFiltered(JdbcTemplate db,LocalDate date,TotalFilter filter,boolean includeArchived) {
        UUID disciplineId=filter.disciplineId();
        if(disciplineId!=null) discipline(db,disciplineId,false);
        var persons=people(db,date);var links=links(db);var preview=rules.preview(db,date,disciplineId);var matching=matches(preview);
        Map<UUID,String> reasons=new HashMap<>();preview.unassigned().forEach(u->reasons.put(u.member().entryId(),u.reason()));
        List<Unassigned> unassigned=new ArrayList<>();
        for(Person p:persons.values()) {
            if(!filter.includesAthlete(p.entry().disciplineId(),p.athlete())) continue;
            Link l=links.get(p.entry().id());if(l!=null && l.categoryId()!=null || exclusion(p)!=null) continue;
            UUID match=matching.get(p.entry().id());
            unassigned.add(new Unassigned(p.entry().id(),p.entry().disciplineId(),p.athlete(),match,l!=null?"MANUALLY_UNASSIGNED":match!=null?"NOT_GENERATED":reasons.getOrDefault(p.entry().id(),"NO_MATCH"),l==null?null:l.originalRuleId()));
        }
        return new Total(categories(db,disciplineId,includeArchived).stream().filter(c->filter.includesCategory(c.disciplineId(),c.parameters())).map(c->view(c,persons,links)).toList(),List.copyOf(unassigned),preview.excluded().stream().filter(e->filter.includesAthlete(e.disciplineId(),e.member().athlete())).toList());
    }
    public CategoryView get(JdbcTemplate db,LocalDate date,UUID id) {return view(category(db,id,false),people(db,date),links(db));}
    public Generation generate(JdbcTemplate db,LocalDate date,UUID disciplineId) {
        return generateFiltered(db,date,TotalFilter.forDiscipline(disciplineId));
    }
    // A published rule set has new IDs. Reconcile never-touched automatic drafts only.
    private static boolean sameWeight(BigDecimal a,BigDecimal b) {return a==null?b==null:b!=null&&a.compareTo(b)==0;}
    private static boolean sameRule(RuleInput a,RuleInput b) {
        return a.name().equals(b.name())&&a.sex()==b.sex()&&a.ageMin()==b.ageMin()&&a.ageMax()==b.ageMax()
            &&a.rankMin()==b.rankMin()&&a.rankMax()==b.rankMax()&&sameWeight(a.weightMin(),b.weightMin())
            &&sameWeight(a.weightMax(),b.weightMax())&&Objects.equals(a.boutRulesId(),b.boutRulesId());
    }
    private static boolean hasLiveBracket(JdbcTemplate db,UUID id) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM brackets WHERE category_id=? AND status <> 'CANCELLED')",Boolean.class,id));
    }
    private static void protectStarted(JdbcTemplate db,UUID id) {
        if(id!=null&&Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM brackets WHERE category_id=? AND status IN ('IN_PROGRESS','COMPLETED','SUBMITTED'))",Boolean.class,id)))
            throw ApiException.conflict("Category has started or finished bouts");
    }
    private void reconcile(JdbcTemplate db,LocalDate date,UUID disciplineId) {
        var current=rules.rules(db,disciplineId,false);
        var matching=matches(rules.preview(db,date,disciplineId));
        var allLinks=links(db);
        for(var c:categories(db,disciplineId,false)) {
            if(!c.autoFill()||c.approvedRevisionId()!=null||hasLiveBracket(db,c.id()))continue;
            var members=allLinks.values().stream().filter(l->c.id().equals(l.categoryId())).toList();
            if(members.stream().anyMatch(l->!"AUTOMATIC".equals(l.type())))continue;
            var equivalent=current.stream().filter(r->r.disciplineId().equals(c.disciplineId())&&sameRule(r.input(),c.parameters())).toList();
            UUID rule=equivalent.size()==1?equivalent.getFirst().id():null;
            for(var l:members) {
                if(rule==null||!rule.equals(matching.get(l.entryId())))db.update("DELETE FROM category_members WHERE entry_id=?",l.entryId());

            }
            if(rule==null)removeEmpty(db,c.id());
            else if(!rule.equals(c.sourceRuleId()))db.update("UPDATE categories SET source_rule_id=?,updated_at=now() WHERE id=?",rule,c.id());
        }
    }
    public Generation generateFiltered(JdbcTemplate db,LocalDate date,TotalFilter filter) {
        UUID disciplineId=filter.disciplineId();
        if(disciplineId!=null) discipline(db,disciplineId,true);
        return tx(db,()->{
            if(filter.ageMin()==null&&filter.ageMax()==null&&filter.sex()==null)reconcile(db,date,disciplineId);
            var preview=rules.preview(db,date,disciplineId);var persons=people(db,date);var links=links(db);var cs=new ArrayList<>(categories(db,disciplineId,false));
            int created=0,assigned=0;List<UUID> skipped=new ArrayList<>();
            for(var group:preview.categories()) {
                var pending=group.members().stream()
                    .filter(m->filter.includesAthlete(group.rule().disciplineId(),m.athlete()))
                    .filter(m->!links.containsKey(m.entryId())).toList();if(pending.isEmpty()) continue;
                var r=group.rule();var same=cs.stream().filter(c->r.id().equals(c.sourceRuleId())).toList();
                UUID target=null;
                if(same.size()==1 && same.getFirst().autoFill() && same.getFirst().approvedRevisionId()==null) target=same.getFirst().id();
                else if(same.isEmpty() && cs.stream().noneMatch(c->c.disciplineId().equals(r.disciplineId()) && overlaps(c.parameters(),r.input()))) {
                    target=insert(db,r.disciplineId(),r.input(),r.id(),true);cs.add(category(db,target,false));created++;
                }
                if(target==null) {pending.forEach(m->skipped.add(m.entryId()));continue;}
                for(var m:pending) {link(db,person(persons,m.entryId()),target,r.id(),"AUTOMATIC",null);assigned++;}
            }
            pruneEmpty(db,disciplineId);
            return new Generation(created,assigned,List.copyOf(skipped),totalFiltered(db,date,filter,false));
        });
    }
    public CategoryView create(JdbcTemplate db,LocalDate date,CategoryInput body) {
        if(body==null||body.entryIds()==null||body.entryIds().isEmpty()||body.entryIds().size()>2000||
            body.entryIds().stream().anyMatch(Objects::isNull)||new HashSet<>(body.entryIds()).size()!=body.entryIds().size())
            throw ApiException.bad("Select at least one distinct entry for the new category");
        return tx(db,()->{
            var r=validate(db,body.disciplineId(),body.parameters());String reason=TotalPolicy.reason(body.overrideReason());
            var persons=people(db,date);var existing=links(db);var matching=matches(rules.preview(db,date,body.disciplineId()));
            Set<UUID> oldCategories=new HashSet<>();
            for(UUID entry:body.entryIds()){
                Person p=person(persons,entry);if(!p.entry().disciplineId().equals(body.disciplineId()))throw ApiException.bad("Category and entry disciplines differ");
                requireEligible(p);TotalPolicy.confirm(TotalPolicy.warnings(r,p.athlete(),sparring(p.discipline())),reason);
                Link old=existing.get(entry);if(old!=null&&old.categoryId()!=null){protectStarted(db,old.categoryId());oldCategories.add(old.categoryId());}
            }
            UUID id=insert(db,body.disciplineId(),r,null,false);
            for(UUID entry:body.entryIds()){
                Link old=existing.get(entry);link(db,person(persons,entry),id,old==null?matching.get(entry):old.originalRuleId(),"MANUAL",reason);
            }
            for(UUID old:oldCategories){freeze(db,old);pruneOne(db,old);}
            return get(db,date,id);
        });
    }
    public CategoryView edit(JdbcTemplate db,LocalDate date,UUID id,CategoryInput body) {
        if(body==null) throw ApiException.bad("Body required");return tx(db,()->{
            var c=category(db,id,true);protectStarted(db,id);if(body.disciplineId()!=null && !c.disciplineId().equals(body.disciplineId())) throw ApiException.bad("Cannot change category discipline");
            var r=validate(db,c.disciplineId(),body.parameters());String reason=TotalPolicy.reason(body.overrideReason());var persons=people(db,date);var links=links(db);
            for(Link l:links.values()) if(id.equals(l.categoryId())) { Person p=person(persons,l.entryId());var w=TotalPolicy.warnings(r,p.athlete(),sparring(p.discipline()));TotalPolicy.confirm(w,reason);if(!w.isEmpty()) link(db,p,id,l.originalRuleId(),"MANUAL",reason); }
            update(db,id,r);return get(db,date,id);
        });
    }
    public Total assign(JdbcTemplate db,LocalDate date,UUID entryId,AssignmentInput body) {
        if(body==null) throw ApiException.bad("Body required");return tx(db,()->{
            var persons=people(db,date);Person p=person(persons,entryId);Link old=links(db).get(entryId);String reason=TotalPolicy.reason(body.overrideReason());UUID target=body.categoryId();
            protectStarted(db,target);if(old!=null)protectStarted(db,old.categoryId());
            if(target!=null) {var c=category(db,target,true);if(!c.disciplineId().equals(p.entry().disciplineId())) throw ApiException.bad("Category and entry disciplines differ");requireEligible(p);discipline(db,c.disciplineId(),true);TotalPolicy.confirm(warnings(c,p),reason);}
            if(old!=null && Objects.equals(old.categoryId(),target) && Objects.equals(old.reason(),reason)) return total(db,date,p.entry().disciplineId(),false);
            UUID original=old==null?matches(rules.preview(db,date,p.entry().disciplineId())).get(entryId):old.originalRuleId();
            link(db,p,target,original,"MANUAL",reason);freeze(db,target);
            if(old!=null&&old.categoryId()!=null&&!Objects.equals(old.categoryId(),target)){freeze(db,old.categoryId());pruneOne(db,old.categoryId());}
            return total(db,date,p.entry().disciplineId(),false);
        });
    }
    public CategoryView merge(JdbcTemplate db,LocalDate date,UUID targetId,MergeInput body) {
        if(body==null || body.sourceCategoryIds()==null || body.sourceCategoryIds().isEmpty() || body.sourceCategoryIds().size()>2000) throw ApiException.bad("sourceCategoryIds required (1..2000)");
        return tx(db,()->{
            var target=category(db,targetId,true);protectStarted(db,targetId);Set<UUID> ids=new HashSet<>(body.sourceCategoryIds());
            if(ids.contains(null) || ids.contains(targetId) || ids.size()!=body.sourceCategoryIds().size()) throw ApiException.bad("Invalid source categories");
            RuleInput combined=target.parameters();
            boolean isSparring=sparring(discipline(db,target.disciplineId(),true));
            for(UUID id:ids) {protectStarted(db,id);var source=category(db,id,true);if(!source.disciplineId().equals(target.disciplineId())) throw ApiException.bad("Cannot merge different disciplines");combined=combinedRange(combined,source.parameters(),isSparring);}
            RuleInput r=validate(db,target.disciplineId(),body.parameters()==null?combined:body.parameters());String reason=TotalPolicy.reason(body.overrideReason());var persons=people(db,date);var links=links(db);
            if(links.values().stream().noneMatch(l->targetId.equals(l.categoryId())||ids.contains(l.categoryId())))throw ApiException.bad("Merged category must contain entries");
            for(Link l:links.values()) if(targetId.equals(l.categoryId()) || ids.contains(l.categoryId())) {
                Person p=person(persons,l.entryId());requireEligible(p);var w=TotalPolicy.warnings(r,p.athlete(),sparring(p.discipline()));TotalPolicy.confirm(w,reason);
            }
            update(db,targetId,r);
            for(Link l:links.values()) if(ids.contains(l.categoryId()) || targetId.equals(l.categoryId())) {
                Person p=person(persons,l.entryId());var w=TotalPolicy.warnings(r,p.athlete(),sparring(p.discipline()));
                if(ids.contains(l.categoryId()) || !w.isEmpty()) link(db,p,targetId,l.originalRuleId(),"MANUAL",reason);
            }
            for(UUID id:ids) removeEmpty(db,id);return get(db,date,targetId);
        });
    }
    // Empty drafts have no historical meaning. Keep only the identity required by revisions/brackets.
    private void removeEmpty(JdbcTemplate db,UUID id) {
        if(Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM category_members WHERE category_id=?)",Boolean.class,id)))
            throw ApiException.conflict("Only an empty category can be removed");
        protectStarted(db,id);
        int deleted=db.update("DELETE FROM categories c WHERE c.id=? AND NOT EXISTS(SELECT 1 FROM category_revisions r WHERE r.category_id=c.id) AND NOT EXISTS(SELECT 1 FROM category_members m WHERE m.category_id=c.id)",id);
        if(deleted==0)db.update("UPDATE categories SET archived=true,auto_fill=false,approved_revision_id=NULL,updated_at=now() WHERE id=? AND NOT archived",id);
    }
    private void pruneOne(JdbcTemplate db,UUID id){
        if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM category_members WHERE category_id=?)",Boolean.class,id)))removeEmpty(db,id);
    }
    private void pruneEmpty(JdbcTemplate db,UUID disciplineId){
        var sql="SELECT c.id FROM categories c WHERE NOT EXISTS(SELECT 1 FROM category_members m WHERE m.category_id=c.id) AND NOT EXISTS(SELECT 1 FROM brackets b WHERE b.category_id=c.id AND b.status IN ('IN_PROGRESS','COMPLETED','SUBMITTED'))"+(disciplineId==null?"":" AND c.discipline_id=?");
        var ids=disciplineId==null?db.queryForList(sql,UUID.class):db.queryForList(sql,UUID.class,disciplineId);
        for(UUID id:ids)removeEmpty(db,id);
    }
    public void archive(JdbcTemplate db,UUID id) {tx(db,()->{category(db,id,true);protectStarted(db,id);removeEmpty(db,id);return null;});}
    // Bounds are the envelope of the two rules, not a relabelled copy of the destination.
    // The destination sex and bout profile remain explicit choices; mismatches remain visible warnings.
    static RuleInput combinedRange(RuleInput a,RuleInput b,boolean sparring){
        int ageMin=Math.min(a.ageMin(),b.ageMin()),ageMax=Math.max(a.ageMax(),b.ageMax());
        TechnicalRank rankMin=a.rankMin().level()<=b.rankMin().level()?a.rankMin():b.rankMin();
        TechnicalRank rankMax=a.rankMax().level()>=b.rankMax().level()?a.rankMax():b.rankMax();
        if(rankMin==TechnicalRank.BEGINNER)rankMin=TechnicalRank.GUP_10;if(rankMax==TechnicalRank.BEGINNER)rankMax=TechnicalRank.GUP_10;
        BigDecimal lo=a.weightMin()==null||b.weightMin()==null?null:a.weightMin().min(b.weightMin());
        BigDecimal hi=a.weightMax()==null||b.weightMax()==null?null:a.weightMax().max(b.weightMax());
        String name=(a.sex()==Sex.MALE?"М":"Ж")+", "+ageMin+(ageMin==ageMax?"":"–"+ageMax)+" лет · "+rankRange(rankMin,rankMax);
        if(sparring)name+=" · "+(lo==null?(hi==null?"без ограничений веса":"до "+num(hi)+" кг"):(hi==null?"свыше "+num(lo)+" кг":"свыше "+num(lo)+" до "+num(hi)+" кг"));
        return new RuleInput(name,a.sex(),ageMin,ageMax,rankMin,rankMax,lo,hi,a.boutRulesId());
    }
    private static String num(BigDecimal n){return n.stripTrailingZeros().toPlainString();}
    private static String rankLabel(TechnicalRank rank){return rank.name().substring(4)+(rank.name().startsWith("GUP")?" гып":" дан");}
    private static String rankRange(TechnicalRank lo,TechnicalRank hi){
        if(lo==hi)return rankLabel(lo);
        if(lo.name().substring(0,3).equals(hi.name().substring(0,3)))return lo.name().substring(4)+"–"+rankLabel(hi);
        return rankLabel(lo)+" — "+rankLabel(hi);
    }
    public CategoryView rename(JdbcTemplate db,LocalDate date,UUID id,RenameInput body) {
        return tx(db,()->{var c=category(db,id,true);protectStarted(db,id);
            if(body==null||body.name()==null||body.name().isBlank()||body.name().length()>300||body.name().indexOf(0)>=0)throw ApiException.bad("Invalid category name");
            String name=body.name().strip();if(!name.equals(c.parameters().name()))
                db.update("UPDATE categories SET name=?,auto_fill=false,approved_revision_id=NULL,updated_at=now() WHERE id=?",name,id);
            return get(db,date,id);
        });
    }
    public Total remove(JdbcTemplate db,LocalDate date,UUID id) {
        return tx(db,()->{var c=category(db,id,true);protectStarted(db,id);
            // Preserve entries and original rule history. A manual unassignment is never auto-filled.
            db.update("UPDATE category_members SET category_id=NULL,assignment_type='MANUAL',override_reason=NULL,assigned_at=now() WHERE category_id=?",id);
            removeEmpty(db,id);return total(db,date,c.disciplineId(),false);
        });
    }
    public Revision approve(JdbcTemplate db,LocalDate date,UUID id,ApprovalInput body) {
        return tx(db,()->{
            var c=category(db,id,true);discipline(db,c.disciplineId(),true);if(c.approvedRevisionId()!=null) return revision(db,id,c.approvedRevisionId());
            String reason=TotalPolicy.reason(body==null?null:body.overrideReason());var persons=people(db,date);var links=links(db).values().stream().filter(l->id.equals(l.categoryId())).toList();
            TotalPolicy.checkApproval(links.size());for(Link l:links) {Person p=person(persons,l.entryId());requireEligible(p);TotalPolicy.confirm(warnings(c,p),reason);}
            UUID rid=UUID.randomUUID();
            db.update("""
                INSERT INTO category_revisions(id,category_id,discipline_id,revision_number,parameters,override_reason)
                SELECT ?,c.id,c.discipline_id,(SELECT COALESCE(MAX(revision_number),0)+1 FROM category_revisions WHERE category_id=c.id),
                jsonb_build_object('name',c.name,'sex',c.sex,'ageMin',c.age_min,'ageMax',c.age_max,'rankMin',c.rank_min,'rankMax',c.rank_max,'weightMin',c.weight_min,'weightMax',c.weight_max,'boutRulesId',c.bout_rules_id,'boutParameters',b.parameters),?
                FROM categories c LEFT JOIN bout_rules b ON b.id=c.bout_rules_id WHERE c.id=?
                """,rid,reason,id);
            db.update("""
                INSERT INTO category_revision_members(revision_id,discipline_id,entry_id,original_rule_id,assignment_type,override_reason)
                SELECT ?,discipline_id,entry_id,original_rule_id,assignment_type,override_reason FROM category_members WHERE category_id=?
                """,rid,id);
            db.update("UPDATE categories SET approved_revision_id=?,auto_fill=false,updated_at=now() WHERE id=?",rid,id);return revision(db,id,rid);
        });
    }
    public List<Revision> approveBatch(JdbcTemplate db,LocalDate date,BatchApprovalInput body){
        if(body==null||body.categoryIds()==null||body.categoryIds().isEmpty()||body.categoryIds().size()>2000||body.categoryIds().stream().anyMatch(Objects::isNull)||new HashSet<>(body.categoryIds()).size()!=body.categoryIds().size())throw ApiException.bad("Provide distinct categories (1..2000)");
        return tx(db,()->body.categoryIds().stream().map(id->approve(db,date,id,new ApprovalInput(null))).toList());
    }
    private JsonNode parse(String text) {try{return json.readTree(text);}catch(java.io.IOException e){throw new IllegalStateException("Invalid revision JSON",e);}}
    public List<Revision> revisions(JdbcTemplate db,UUID id) {
        category(db,id,false);
        return db.query("SELECT id,category_id,discipline_id,revision_number,parameters::text,approved_at,approved_by,override_reason FROM category_revisions WHERE category_id=? ORDER BY revision_number",(r,i)->new Revision(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getObject(3,UUID.class),r.getInt(4),parse(r.getString(5)),r.getObject(6,OffsetDateTime.class),r.getObject(7,UUID.class),r.getString(8),List.of()),id).stream().map(r->new Revision(r.id(),r.categoryId(),r.disciplineId(),r.revisionNumber(),r.parameters(),r.approvedAt(),r.approvedBy(),r.overrideReason(),db.query("SELECT entry_id,original_rule_id,assignment_type::text,override_reason FROM category_revision_members WHERE revision_id=? ORDER BY entry_id",(s,i)->new RevisionMember(s.getObject(1,UUID.class),s.getObject(2,UUID.class),s.getString(3),s.getString(4)),r.id()))).toList();
    }
    public Revision revision(JdbcTemplate db,UUID id,UUID revisionId) {return revisions(db,id).stream().filter(r->r.id().equals(revisionId)).findFirst().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"Revision not found"));}
}

