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
import static ru.cus.server.BracketService.*;
import static ru.cus.server.MatService.*;

/** Only for an empty disposable PostgreSQL fixture. Never use a tournament database. */
public final class Stage6DatabaseSelfTest {
    public static void main(String[] args){
        if(args.length!=1||!args[0].equals("--isolated-fixture"))throw new IllegalArgumentException("Fresh fixture required");
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:55442/postgres","fixture6","");
        var db=new JdbcTemplate(ds);
        if(Boolean.TRUE.equals(db.queryForObject("SELECT to_regclass('public.athletes') IS NOT NULL",Boolean.class)))throw new IllegalStateException("Fixture is not empty");
        Flyway.configure().dataSource(ds).locations("classpath:db/tournament").load().migrate();
        var registry=new RegistryService();var rules=new CategoryRuleService(registry);var totals=new TotalService(registry,rules,new ObjectMapper());var brackets=new BracketService(totals,registry);var mats=new MatService(brackets);
        LocalDate date=LocalDate.of(2026,12,20);UUID tul=registry.disciplines(db).stream().filter(d->d.code().equals("TUL")).findFirst().orElseThrow().id();
        UUID club=registry.saveClub(db,null,new ClubInput("Fixture club",null,null)).id();
        List<RuleInput> inputs=new ArrayList<>();int age=8;
        for(int count:List.of(2,3,4,5,8)){
            inputs.add(new RuleInput("Age "+age,Sex.MALE,age,age,TechnicalRank.GUP_10,TechnicalRank.DAN_9,null,null,null));
            for(int i=0;i<count;i++){var a=registry.saveAthlete(db,date,null,new AthleteInput("Age"+age+"-"+i,"Athlete",null,date.minusYears(age),Sex.MALE,TechnicalRank.GUP_6,null,null,null,club,null,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE));registry.createEntry(db,new EntryInput(a.id(),tul,EntryStatus.REGISTERED));}
            age++;
        }
        rules.replace(db,tul,new CategoryRuleService.RuleSet(inputs));
        var one=totals.generateFiltered(db,date,new TotalFilter(tul,8,8,Sex.MALE));check(one.assignedEntries()==2,"filtered generation");
        var first=one.total().categories().getFirst().category().id();totals.approve(db,date,first,new ApprovalInput(null));
        check(totals.generate(db,date,tul).assignedEntries()==20,"remaining generation");
        List<BracketService.View> views=new ArrayList<>();
        for(var c:totals.total(db,date,tul,false).categories()){
            int n=c.members().size();if(!c.approved())totals.approve(db,date,c.category().id(),new ApprovalInput(null));
            var v=brackets.draw(db,date,c.category().id(),new DrawInput(n==5));views.add(v);
            check(v.bracket().format()==(n==3||n==4?BracketEngine.Format.ROUND:BracketEngine.Format.OLYMPIC),"format "+n);
            check(v.bracket().thirdPlaceMatch()==(n==5),"bronze "+n);
            if(n==5)check(v.matches().stream().filter(m->m.status()==BracketEngine.State.BYE).count()==3,"BYEs");
            var entries=new ArrayList<>(v.slots().stream().map(BracketService.Slot::entryId).toList());int i=0,j=1;while(entries.get(i)==null)i++;while(j==i||entries.get(j)==null)j++;Collections.swap(entries,i,j);
            var swapped=brackets.slots(db,date,v.bracket().id(),new SlotsInput(entries));check(swapped.slots().stream().map(BracketService.Slot::entryId).toList().equals(entries),"swap");
            var order=new ArrayList<>(v.matches().stream().map(BracketService.Match::number).toList());Collections.reverse(order);
            var ordered=brackets.order(db,date,v.bracket().id(),new OrderInput(order));check(ordered.matches().stream().sorted(Comparator.comparingInt(BracketService.Match::executionOrder)).map(BracketService.Match::number).toList().equals(order),"order");
        }
        var a=mats.create(db,new MatInput("Mat A",true));var b=mats.create(db,new MatInput("Mat B",true));UUID x=views.get(0).bracket().id(),y=views.get(1).bracket().id();
        mats.assign(db,x,new Assignment(a.id()),false);mats.assign(db,y,new Assignment(a.id()),false);mats.order(db,a.id(),new QueueInput(List.of(y,x)));
        check(mats.queue(db,a.id()).brackets().stream().map(BracketService.Header::id).toList().equals(List.of(y,x)),"queue order");
        mats.assign(db,x,new Assignment(b.id()),false);check(mats.queue(db,a.id()).brackets().size()==1&&mats.queue(db,b.id()).brackets().getFirst().id().equals(x),"move");
        mats.recall(db,x);check(mats.queue(db,b.id()).brackets().isEmpty(),"recall");brackets.cancel(db,date,x);check(brackets.get(db,date,x).bracket().status()==BracketService.Status.CANCELLED,"cancel");
        System.out.println("Stage6DatabaseSelfTest passed (PostgreSQL 16)");
    }
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
