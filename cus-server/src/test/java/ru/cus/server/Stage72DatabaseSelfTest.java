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
import static ru.cus.server.MatService.*;
import static ru.cus.server.BracketService.*;
import static ru.cus.server.MatchEngine.*;

/** Use only a newly initialized, disposable PostgreSQL instance on port 55443. */
public final class Stage72DatabaseSelfTest {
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
        UUID source=generated.categories().stream().filter(c->c.members().getFirst().entryId().equals(first)).findFirst().orElseThrow().category().id();
        UUID target=generated.categories().stream().filter(c->c.members().getFirst().entryId().equals(second)).findFirst().orElseThrow().category().id();
        totals.assign(db,date,first,new AssignmentInput(target,null));
        check(count(db,source)==0,"empty source removed");
        check(totals.get(db,date,target).members().size()==2,"transfer without reason despite rank mismatch");
        totals.approve(db,date,target,new ApprovalInput(null));
        var brackets=new BracketService(totals,registry);var mats=new MatService(brackets);var matches=new MatchService(brackets,new ObjectMapper());
        var v=brackets.draw(db,date,target,new DrawInput(false));UUID bracket=v.bracket().id();
        check(v.bracket().categoryName().equals("Туль · М, 10–11 лет · 8–7 гып"),"name derived from immutable revision");
        var mat=mats.create(db,new MatInput("Mat 1",true));
        mats.assign(db,bracket,new Assignment(mat.id()),false);
        var m=v.matches().getFirst();
        check(mats.nextMatch(db,mat.id(),new NextMatch(m.id())).nextMatchId().equals(m.id()),"next match selected");
        check(mats.fights(db,date,mat.id()).fights().getFirst().match().id().equals(m.id()),"marked fight in queue");
        var attempt=matches.start(db,date,bracket,m.id(),new MatchService.StartInput(m.redEntryId(),m.blueEntryId(),new ObjectMapper().createObjectNode()));
        check(mats.fights(db,date,mat.id()).fights().getFirst().runningAttemptId().equals(attempt.id()),"running attempt identity");
        guarded(()->mats.recall(db,bracket));
        guarded(()->mats.delete(db,mat.id()));
        check(mats.queue(db,mat.id()).nextMatchId()==null,"start clears marked match");
        matches.finish(db,bracket,m.id(),attempt.id(),new MatchService.FinishInput(Result.RED_WIN,5,0,Decision.JUDGES,true,null,flags(5)));
        check(db.queryForObject("SELECT count(*) FROM judge_results WHERE attempt_id=?",Integer.class,attempt.id())==5,"tul flags stored");
        check(mats.recall(db,bracket).matId()==null,"recall complete");
        mats.assign(db,bracket,new Assignment(mat.id()),false);
        check(mats.submit(db,bracket).status()==Status.SUBMITTED,"submit");
        check(mats.assign(db,bracket,new Assignment(mat.id()),true).status()==Status.COMPLETED,"reopen submitted");
        var preview=matches.resetPreview(db,bracket,m.id());
        check(!preview.runningBlocked()&&preview.affected().size()==1&&preview.affected().getFirst().acceptedAttemptId().equals(attempt.id()),"reset preview");
        var reset=matches.reset(db,date,bracket,m.id(),new MatchService.ResetInput(List.of(attempt.id()),List.of(),"Повторное проведение боя"));
        check(reset.matches().getFirst().status()==BracketEngine.State.READY,"previous match ready again");
        var secondAttempt=matches.start(db,date,bracket,m.id(),new MatchService.StartInput(m.redEntryId(),m.blueEntryId(),new ObjectMapper().createObjectNode()));
        check(secondAttempt.attemptNumber()==2,"second attempt");
        matches.finish(db,bracket,m.id(),secondAttempt.id(),new MatchService.FinishInput(Result.BLUE_WIN,1,4,Decision.JUDGES,true,null,List.of()));
        check(db.queryForObject("SELECT count(*) FROM judge_results WHERE attempt_id=?",Integer.class,secondAttempt.id())==0,"aggregate tul has no fabricated flags");
        check(db.queryForObject("SELECT count(*) FROM result_invalidations WHERE attempt_id=?",Integer.class,attempt.id())==1,"old result preserved in history");
        check(brackets.get(db,date,bracket).matches().getFirst().acceptedAttemptId().equals(secondAttempt.id()),"new result accepted");
        check(mats.submit(db,bracket).status()==Status.SUBMITTED,"resubmit");
        var repeated=matches.reset(db,date,bracket,m.id(),new MatchService.ResetInput(List.of(secondAttempt.id()),List.of(),"После сдачи"));
        check(repeated.matches().getFirst().status()==BracketEngine.State.READY,"reset submitted directly");
        mats.assign(db,bracket,new Assignment(mat.id()),false);
        var thirdAttempt=matches.start(db,date,bracket,m.id(),new MatchService.StartInput(m.redEntryId(),m.blueEntryId(),new ObjectMapper().createObjectNode()));
        check(!mats.get(db,mat.id()).controllerConnected(),"no controlling session");
        guarded(()->matches.recover(db,date,bracket,m.id(),new MatchService.RecoveryInput(UUID.randomUUID())));
        check(brackets.get(db,date,bracket).matches().getFirst().status()==BracketEngine.State.IN_PROGRESS,"stale recovery leaves running bout intact");
        check(matches.recover(db,date,bracket,m.id(),new MatchService.RecoveryInput(thirdAttempt.id())).matches().getFirst().status()==BracketEngine.State.READY,"organizer recovers disconnected bout");
        check(db.queryForObject("SELECT count(*) FROM match_results WHERE attempt_id IN (?,?)",Integer.class,attempt.id(),secondAttempt.id())==2,"past results preserved");
        check(mats.recall(db,bracket).matId()==null,"recall after recovery");
        mats.assign(db,bracket,new Assignment(mat.id()),false);
        var orphan=matches.start(db,date,bracket,m.id(),new MatchService.StartInput(m.redEntryId(),m.blueEntryId(),new ObjectMapper().createObjectNode()));
        db.update("UPDATE match_attempts SET status='CANCELLED',finished_at=now() WHERE id=?",orphan.id());
        check(matches.recover(db,date,bracket,m.id(),new MatchService.RecoveryInput(null)).matches().getFirst().status()==BracketEngine.State.READY,"repair orphan flag");
        var fourthAttempt=matches.start(db,date,bracket,m.id(),new MatchService.StartInput(m.redEntryId(),m.blueEntryId(),new ObjectMapper().createObjectNode()));
        check(brackets.cancel(db,date,bracket).bracket().status()==Status.CANCELLED,"cancel while running");
        check(db.queryForObject("SELECT status::text FROM match_attempts WHERE id=?",String.class,thirdAttempt.id()).equals("CANCELLED"),"recovered attempt closed");
        check(db.queryForObject("SELECT status::text FROM match_attempts WHERE id=?",String.class,fourthAttempt.id()).equals("CANCELLED"),"active attempt closed");
        var replacement=brackets.draw(db,date,target,new DrawInput(false));
        mats.assign(db,replacement.bracket().id(),new Assignment(mat.id()),false);
        mats.delete(db,mat.id());
        check(mats.list(db).isEmpty(),"deleted mat hidden");
        check(brackets.get(db,date,replacement.bracket().id()).bracket().matId()==null,"mat deletion returns bracket");
        System.out.println("Stage72DatabaseSelfTest passed (including 7.5 cases)");
    }
    private static UUID entry(RegistryService r,JdbcTemplate db,LocalDate date,UUID discipline,UUID club,String name,TechnicalRank rank){
        var a=r.saveAthlete(db,date,null,new AthleteInput(name,"Athlete",null,date.minusYears(10),Sex.MALE,rank,null,null,null,club,null,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE));
        return r.createEntry(db,new EntryInput(a.id(),discipline,EntryStatus.REGISTERED)).id();
    }
    private static int count(JdbcTemplate db,UUID id){return db.queryForObject("SELECT count(*) FROM categories WHERE id=?",Integer.class,id);}
    private static List<MatchService.Judge> flags(int red){return java.util.stream.IntStream.rangeClosed(1,5).mapToObj(i->new MatchService.Judge(i,null,null,i<=red?MatchService.Vote.RED:MatchService.Vote.BLUE)).toList();}
    private static void guarded(Runnable f){try{f.run();throw new AssertionError("Operation must fail");}catch(ApiException expected){}}
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
