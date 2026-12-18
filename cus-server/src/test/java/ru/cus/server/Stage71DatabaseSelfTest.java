package ru.cus.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.time.LocalDate;
import java.util.*;
import static ru.cus.server.RegistryService.*;
import static ru.cus.server.CategoryRuleEngine.*;
import static ru.cus.server.TotalService.*;

/** Use only a newly initialized, disposable PostgreSQL instance on port 55443. */
public final class Stage71DatabaseSelfTest {
    public static void main(String[] args) {
        if(args.length!=1||!args[0].equals("--isolated-fixture"))throw new IllegalArgumentException("Fresh fixture required");
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:55443/postgres","fixture7","");
        var db=new JdbcTemplate(ds);
        if(Boolean.TRUE.equals(db.queryForObject("SELECT to_regclass('public.athletes') IS NOT NULL",Boolean.class)))throw new IllegalStateException("Fixture is not empty");
        Flyway.configure().dataSource(ds).locations("classpath:db/tournament").load().migrate();
        var registry=new RegistryService();var rules=new CategoryRuleService(registry);var totals=new TotalService(registry,rules,new ObjectMapper());
        var date=LocalDate.of(2026,12,20);UUID tul=registry.disciplines(db).stream().filter(d->d.code().equals("TUL")).findFirst().orElseThrow().id();
        var club=registry.saveClub(db,null,new ClubInput("Fixture club",null,null)).id();
        var lo=new RuleInput("10-9",Sex.MALE,10,11,TechnicalRank.GUP_10,TechnicalRank.GUP_9,null,null,null);
        var hi=new RuleInput("8-7",Sex.MALE,10,11,TechnicalRank.GUP_8,TechnicalRank.GUP_7,null,null,null);
        UUID first=entry(registry,db,date,tul,club,"First",TechnicalRank.GUP_10);
        UUID second=entry(registry,db,date,tul,club,"Second",TechnicalRank.GUP_8);
        rules.replace(db,tul,new CategoryRuleService.RuleSet(List.of(lo,hi)));
        var generated=totals.generate(db,date,tul).total();
        check(generated.categories().size()==2,"automatic groups");
        var source=generated.categories().stream().filter(c->c.members().getFirst().entryId().equals(first)).findFirst().orElseThrow().category().id();
        var target=generated.categories().stream().filter(c->c.members().getFirst().entryId().equals(second)).findFirst().orElseThrow().category().id();
        var combined=totals.merge(db,date,target,new MergeInput(List.of(source),null,null));
        check(combined.members().size()==2,"merged roster");
        check(combined.category().parameters().rankMin()==TechnicalRank.GUP_10&&combined.category().parameters().rankMax()==TechnicalRank.GUP_7&&combined.category().parameters().name().contains("10–7 гып"),"merged bounds and name");
        check(count(db,source)==0,"hard-delete empty source");
        check(totals.generate(db,date,tul).total().categories().size()==1,"no auto-resurrection");
        guarded(()->totals.create(db,date,new CategoryInput(tul,lo,null)));
        var created=totals.create(db,date,new CategoryInput(tul,lo,null,List.of(first)));
        UUID createdId=created.category().id();
        check(created.members().size()==1&&totals.get(db,date,target).members().size()==1,"atomic create and transfer");
        guarded(()->totals.create(db,date,new CategoryInput(tul,lo,null,List.of(UUID.randomUUID()))));
        check(totals.get(db,date,target).members().size()==1,"invalid creation rolled back");
        totals.assign(db,date,first,new AssignmentInput(target,null));
        check(count(db,createdId)==0,"last member moved; empty category deleted");
        totals.approve(db,date,target,new ApprovalInput(null));
        totals.remove(db,date,target);
        check(count(db,target)==1&&totals.get(db,date,target).category().archived(),"historical category archived");
        check(totals.revisions(db,target).size()==1,"history preserved");
        check(totals.generate(db,date,tul).total().unassigned().size()==2,"manual unassignment preserved");
        UUID legacy=UUID.randomUUID();
        db.update("INSERT INTO categories(id,discipline_id,name,sex,age_min,age_max,rank_min,rank_max,archived) VALUES (?,?,?,'MALE',10,11,'GUP_10','GUP_9',true)",legacy,tul,"Legacy empty category");
        totals.generate(db,date,tul);
        check(count(db,legacy)==0&&count(db,target)==1,"legacy empty drafts removed, history retained");
        var last=totals.create(db,date,new CategoryInput(tul,lo,null,List.of(first)));
        totals.assign(db,date,first,new AssignmentInput(null,null));
        check(count(db,last.category().id())==0,"last member unassigned; empty category deleted");
        check(db.queryForObject("SELECT count(*) FROM categories WHERE NOT archived AND NOT EXISTS(SELECT 1 FROM category_members WHERE category_id=categories.id)",Integer.class)==0,"no active empty categories");
        System.out.println("Stage71DatabaseSelfTest passed");
    }
    private static UUID entry(RegistryService r,JdbcTemplate db,LocalDate date,UUID discipline,UUID club,String name,TechnicalRank rank){
        var a=r.saveAthlete(db,date,null,new AthleteInput(name,"Athlete",null,date.minusYears(10),Sex.MALE,rank,null,null,null,club,null,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE));
        return r.createEntry(db,new EntryInput(a.id(),discipline,EntryStatus.REGISTERED)).id();
    }
    private static int count(JdbcTemplate db,UUID id){return db.queryForObject("SELECT count(*) FROM categories WHERE id=?",Integer.class,id);}
    private static void guarded(Runnable f){try{f.run();throw new AssertionError("Operation must fail");}catch(ApiException expected){}}
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
