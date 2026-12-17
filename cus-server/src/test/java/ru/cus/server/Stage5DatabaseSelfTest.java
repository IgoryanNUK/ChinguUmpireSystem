package ru.cus.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.time.LocalDate;
import java.util.*;
import static ru.cus.server.RegistryService.*;
import static ru.cus.server.CategoryRuleEngine.*;
import static ru.cus.server.CategoryRuleService.*;
import static ru.cus.server.TotalService.*;

/** Opt-in test, ONLY on a fresh isolated database on port 55441. */
public final class Stage5DatabaseSelfTest {
    private static final LocalDate DATE=LocalDate.of(2026,12,20);
    public static void main(String[] args){
        if(args.length!=1||!args[0].equals("--isolated-fixture"))throw new IllegalArgumentException("Fresh fixture required");
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:55441/postgres","fixture5","");
        var db=new JdbcTemplate(ds);
        if(Boolean.TRUE.equals(db.queryForObject("SELECT to_regclass('public.athletes') IS NOT NULL",Boolean.class)))throw new IllegalStateException("Fixture is not empty");
        Flyway.configure().dataSource(ds).locations("classpath:db/tournament").load().migrate();
        var registry=new RegistryService();var rules=new CategoryRuleService(registry);var totals=new TotalService(registry,rules,new ObjectMapper());
        UUID tul=registry.disciplines(db).stream().filter(d->d.code().equals("TUL")).findFirst().orElseThrow().id();
        UUID club=registry.saveClub(db,null,new ClubInput("Fixture club",null,null)).id();
        List<Athlete> a=new ArrayList<>();List<Entry> entries=new ArrayList<>();
        for(int i=0;i<5;i++){
            int age=i<2?12:i<4?13:15;
            var athlete=registry.saveAthlete(db,DATE,null,new AthleteInput("Fixture"+i,"Athlete",null,DATE.minusYears(age),Sex.MALE,TechnicalRank.GUP_6,null,null,null,club,null,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE));
            a.add(athlete);entries.add(registry.createEntry(db,new EntryInput(athlete.id(),tul,EntryStatus.REGISTERED)));
        }
        RuleInput p=new RuleInput("12",Sex.MALE,12,12,TechnicalRank.GUP_10,TechnicalRank.DAN_9,null,null,null);
        RuleInput q=new RuleInput("13",Sex.MALE,13,13,TechnicalRank.GUP_10,TechnicalRank.DAN_9,null,null,null);
        rules.replace(db,tul,new RuleSet(List.of(p,q)));
        var preview=rules.preview(db,DATE,tul);check(preview.assigned()==4&&preview.unassigned().size()==1,"preview");
        var generation=totals.generate(db,DATE,tul);check(generation.createdCategories()==2&&generation.assignedEntries()==4,"generate");
        var rows=generation.total().categories();UUID first=rows.stream().filter(c->c.category().parameters().name().equals("12")).findFirst().orElseThrow().category().id();
        UUID second=rows.stream().filter(c->c.category().parameters().name().equals("13")).findFirst().orElseThrow().category().id();
        try{totals.assign(db,DATE,entries.get(0).id(),new AssignmentInput(second,null));throw new AssertionError("reason required");}catch(ApiException expected){}
        totals.assign(db,DATE,entries.get(0).id(),new AssignmentInput(second,"Fixture override"));
        check(totals.generate(db,DATE,tul).assignedEntries()==0,"no overwrite");
        check(totals.get(db,DATE,second).members().size()==3,"manual transfer");
        RuleInput combined=new RuleInput("12–13",Sex.MALE,12,13,TechnicalRank.GUP_10,TechnicalRank.DAN_9,null,null,null);
        var merged=totals.merge(db,DATE,second,new MergeInput(List.of(first),combined,null));check(merged.members().size()==4,"merge");
        // Deleting an unapproved draft member removes the entry and membership together.
        registry.deleteAthlete(db,a.get(1).id());check(totals.get(db,DATE,second).members().size()==3,"draft deletion");
        totals.approve(db,DATE,second,new ApprovalInput(null));
        // Add an unprotected second discipline entry and ensure a rejected delete leaves it intact.
        UUID spar=registry.disciplines(db).stream().filter(d->d.code().equals("SPARRING")).findFirst().orElseThrow().id();
        registry.createEntry(db,new EntryInput(a.get(0).id(),spar,EntryStatus.REGISTERED));
        try{registry.deleteAthlete(db,a.get(0).id());throw new AssertionError("approved history not protected");}catch(ApiException expected){check(expected.getStatusCode().value()==409,"conflict");}
        check(registry.entries(db,a.get(0).id(),null).size()==2,"protected deletion rolls back");
        check(totals.get(db,DATE,second).members().size()==3,"approved composition retained");
        registry.deleteAthlete(db,a.get(4).id());check(registry.entries(db,a.get(4).id(),null).isEmpty(),"plain entries deleted");
        check(registry.athletes(db,DATE,null).size()==3,"athletes remaining");
        System.out.println("Stage5DatabaseSelfTest passed (PostgreSQL 16)");
    }
    private static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
}
