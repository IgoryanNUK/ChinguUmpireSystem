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
import static ru.cus.server.MatchEngine.*;

/** Disposable PostgreSQL database only. */
public final class Stage7DatabaseSelfTest {
    public static void main(String[] args){
        if(args.length!=1||!args[0].equals("--isolated-fixture"))throw new IllegalArgumentException("Fresh fixture required");
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:55443/postgres","fixture7","");
        var db=new JdbcTemplate(ds);
        if(Boolean.TRUE.equals(db.queryForObject("SELECT to_regclass('public.athletes') IS NOT NULL",Boolean.class)))throw new IllegalStateException("Fixture is not empty");
        Flyway.configure().dataSource(ds).locations("classpath:db/tournament").load().migrate();
        var registry=new RegistryService();var rules=new CategoryRuleService(registry);var totals=new TotalService(registry,rules,new ObjectMapper());var brackets=new BracketService(totals,registry);var mats=new MatService(brackets);
        LocalDate date=LocalDate.of(2026,12,20);UUID tul=registry.disciplines(db).stream().filter(d->d.code().equals("TUL")).findFirst().orElseThrow().id();
        UUID club=registry.saveClub(db,null,new ClubInput("Fixture club",null,null)).id();
        List<RuleInput> inputs=new ArrayList<>();int age=8;
        for(int count:List.of(2,3,4,5,12)){
            inputs.add(new RuleInput("Age "+age,Sex.MALE,age,age,TechnicalRank.GUP_10,TechnicalRank.DAN_9,null,null,null));
            for(int i=0;i<count;i++){var a=registry.saveAthlete(db,date,null,new AthleteInput("Age"+age+"-"+i,"Athlete",null,date.minusYears(age),Sex.MALE,TechnicalRank.GUP_6,null,null,null,club,null,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE));registry.createEntry(db,new EntryInput(a.id(),tul,EntryStatus.REGISTERED));}
            age++;
        }
        rules.replace(db,tul,new CategoryRuleService.RuleSet(inputs));
        var first=totals.generate(db,date,tul);
        check(first.assignedEntries()==26&&first.createdCategories()==5,"automatic generation");
        check(totals.generate(db,date,tul).assignedEntries()==0,"idempotence");
        var before=first.total().categories();
        UUID c8=before.get(0).category().id(),c9=before.get(1).category().id(),c10=before.get(2).category().id(),c11=before.get(3).category().id(),c12=before.get(4).category().id();
        UUID manualEntry=before.get(0).members().getFirst().entryId();
        totals.assign(db,date,manualEntry,new AssignmentInput(c9,"Chief judge decision"));
        totals.rename(db,date,c9,new RenameInput("Renamed"));
        guarded(()->totals.approveBatch(db,date,new BatchApprovalInput(List.of(c10,c8))));check(!totals.get(db,date,c10).approved(),"approval batch rollback");
        totals.approveBatch(db,date,new BatchApprovalInput(List.of(c10)));
        // Replace entire ruleset (new IDs), change age 11 name, but keep manual and approved decisions.
        inputs.set(3,new RuleInput("Revised 11",Sex.MALE,11,11,TechnicalRank.GUP_10,TechnicalRank.DAN_9,null,null,null));
        rules.replace(db,tul,new CategoryRuleService.RuleSet(inputs));
        var again=totals.generate(db,date,tul);
        check(again.createdCategories()==1&&again.assignedEntries()==5,"draft reconciliation");
        check(totals.get(db,date,c9).category().parameters().name().equals("Renamed"),"manual name preserved");
        check(totals.get(db,date,c9).members().stream().anyMatch(a->a.entryId().equals(manualEntry)),"manual move preserved");
        check(totals.get(db,date,c10).approved(),"approval preserved");
        check(db.queryForObject("SELECT count(*) FROM categories WHERE id=?",Integer.class,c11)==0,"superseded draft deleted");
        check(totals.get(db,date,c12).members().size()==12,"equivalent rule same category");
        var deleted=totals.remove(db,date,c9);
        check(deleted.unassigned().size()==4,"remove releases populated category");
        check(totals.generate(db,date,tul).assignedEntries()==0,"manual unassignment not regenerated");
        check(totals.get(db,date,c8).members().size()==1,"other category unchanged");
        // Merge singles into actual category with explicit deviation.
        totals.merge(db,date,c12,new MergeInput(List.of(c8),null,"Chief judge decision"));
        check(totals.get(db,date,c12).members().size()==13,"merge");
        check(db.queryForObject("SELECT count(*) FROM categories WHERE id=?",Integer.class,c8)==0,"merged draft deleted");
        totals.approve(db,date,c12,new ApprovalInput("Chief judge decision"));
        var revised=again.total().categories().stream().filter(c->c.category().parameters().name().equals("Revised 11")).findFirst().orElseThrow().category().id();
        guarded(()->brackets.drawBatch(db,date,new DrawBatchInput(List.of(c12,revised),false)));
        check(brackets.list(db,new BracketFilter(null,null,null,null,null,null,null,false,null,null)).isEmpty(),"draw batch rollback");
        var drawn=brackets.drawBatch(db,date,new DrawBatchInput(List.of(c12,c10),false));
        var olympic=brackets.get(db,date,drawn.getFirst().id());
        check(olympic.matches().stream().filter(m->m.status()==BracketEngine.State.BYE).count()==3,"BYE count");
        var occupied=olympic.slots().stream().filter(x->x.entryId()!=null).toList();
        UUID a=occupied.get(0).entryId(),b=occupied.getLast().entryId();
        var swapped=brackets.swap(db,date,olympic.bracket().id(),new SwapInput(a,b));
        check(swapped.slots().get(occupied.get(0).position()-1).entryId().equals(b),"atomic direct swap");
        var rv=brackets.get(db,date,drawn.getLast().id());
        check(rv.bracket().format()==BracketEngine.Format.ROUND,"round format");
        var bout=rv.matches().getFirst();
        var flip=brackets.corners(db,date,rv.bracket().id(),bout.id());
        check(flip.matches().getFirst().redEntryId().equals(bout.blueEntryId())&&flip.matches().getFirst().blueEntryId().equals(bout.redEntryId()),"corner swap");
        check(flip.matches().subList(1,flip.matches().size()).equals(rv.matches().subList(1,rv.matches().size())),"other matches unchanged");
        var mat=mats.create(db,new MatInput("Mat 1",true));
        mats.assign(db,rv.bracket().id(),new Assignment(mat.id()),false);
        var matchService=new MatchService(brackets,new ObjectMapper());
        var m=flip.matches().getFirst();
        var attempt=matchService.start(db,date,rv.bracket().id(),m.id(),new MatchService.StartInput(m.redEntryId(),m.blueEntryId(),new ObjectMapper().createObjectNode()));
        UUID senior=UUID.randomUUID();db.update("INSERT INTO access_sessions(id,activation_id,token_hash,expires_at) VALUES (?,?,?,now()+interval '1 hour')",senior,UUID.randomUUID(),new byte[32]);
        db.update("UPDATE mats SET controller_session_id=? WHERE id=?",senior,mat.id());
        AccessService.releaseIdleSeniorControl(db,mat.id(),senior);check(mats.get(db,mat.id()).controllerConnected(),"keep controls while running");
        guarded(()->totals.rename(db,date,c10,new RenameInput("Danger")));
        guarded(()->totals.remove(db,date,c10));
        guarded(()->brackets.swap(db,date,rv.bracket().id(),new SwapInput(m.redEntryId(),m.blueEntryId())));
        matchService.finish(db,rv.bracket().id(),m.id(),attempt.id(),new MatchService.FinishInput(Result.RED_WIN,3,2,Decision.JUDGES,true,null,flags(3)));
        guarded(()->totals.remove(db,date,c10));
        AccessService.releaseIdleSeniorControl(db,mat.id(),UUID.randomUUID());check(mats.get(db,mat.id()).controllerConnected(),"never release another session");
        AccessService.releaseIdleSeniorControl(db,mat.id(),senior);check(!mats.get(db,mat.id()).controllerConnected(),"release automatically when idle");
        check(brackets.get(db,date,rv.bracket().id()).matches().getFirst().status()==BracketEngine.State.COMPLETED,"result preserved");
        System.out.println("Stage7DatabaseSelfTest passed (PostgreSQL 16)");
    }
    private static List<MatchService.Judge> flags(int red){return java.util.stream.IntStream.rangeClosed(1,5).mapToObj(i->new MatchService.Judge(i,null,null,i<=red?MatchService.Vote.RED:MatchService.Vote.BLUE)).toList();}
    private static void guarded(Runnable f){try{f.run();throw new AssertionError("Operation must be rejected");}catch(ApiException expected){}}
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
