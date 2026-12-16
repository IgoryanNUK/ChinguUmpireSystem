package ru.cus.server;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.RegistrationImportService.*;
import static ru.cus.server.RegistryService.*;

class RegistrationImportServiceTest {
    static final LocalDate DATE=LocalDate.of(2026,12,20);
    static final UUID CLUB=UUID.randomUUID(), COACH=UUID.randomUUID(), TUL=UUID.randomUUID(), SPARRING=UUID.randomUUID();
    static final Snapshot EMPTY=new Snapshot(List.of(),List.of(),List.of(),List.of(
            new TournamentService.Discipline(TUL,"TUL","Tul","INDIVIDUAL",true),
            new TournamentService.Discipline(SPARRING,"SPARRING","Sparring","INDIVIDUAL",true)));
    static Row row(String name,String club,BigDecimal weight,List<String> codes) {
        return new Row(name,"Test",null,DATE.minusYears(8),Sex.MALE,TechnicalRank.GUP_9,null,weight,null,club,null,
                new CoachInput("Coach","A.","B."),null,codes);
    }
    @Test void normalizesAndPrepares() {
        var p=plan(new Batch(List.of(row("  Sample  ","  Club  ",new BigDecimal("28.125"),List.of("tul","SPARRING","TUL")))),DATE,EMPTY);
        assertEquals(1,p.preview().valid()); assertEquals("Sample",p.prepared().getFirst().input().lastName());
        assertEquals("Club",p.prepared().getFirst().clubName()); assertEquals(List.of(TUL,SPARRING),p.prepared().getFirst().disciplineIds());
    }
    @Test void duplicatesAndMissingWeight() {
        var p=plan(new Batch(List.of(row("Sample","Club",null,List.of("SPARRING")),row(" sample ","Club",null,List.of("TUL")))),DATE,EMPTY);
        assertEquals(0,p.preview().valid());
        assertTrue(p.preview().rows().getFirst().issues().stream().anyMatch(i->i.code().equals("WEIGHT_REQUIRED")));
        assertTrue(p.preview().rows().getLast().issues().stream().anyMatch(i->i.code().equals("DUPLICATE_IN_BATCH")));
    }
    @Test void reuseAndAmbiguity() {
        var s=new Snapshot(List.of(new Club(CLUB,"Club",null,null)),List.of(new Coach(COACH,"coach","a.","b.")),List.of(),EMPTY.disciplines());
        var p=plan(new Batch(List.of(row("Sample"," CLUB ",null,List.of("TUL")))),DATE,s);
        assertEquals(CLUB,p.prepared().getFirst().clubId()); assertEquals(COACH,p.prepared().getFirst().coachId());
        var ambiguous=new Snapshot(List.of(s.clubs().getFirst(),new Club(UUID.randomUUID(),"club",null,null)),s.coaches(),List.of(),s.disciplines());
        assertEquals(0,plan(new Batch(List.of(row("Sample","Club",null,List.of("TUL")))),DATE,ambiguous).preview().valid());
    }
    @Test void existingAthleteIsNotOverwritten() {
        UUID id=UUID.randomUUID();
        var a=new Athlete(id,"sample","TEST",null,DATE.minusYears(8),8,Sex.MALE,TechnicalRank.GUP_9,null,null,null,CLUB,null,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE,null,null,"Club",null);
        var s=new Snapshot(List.of(new Club(CLUB,"Club",null,null)),List.of(),List.of(a),EMPTY.disciplines());
        var p=plan(new Batch(List.of(row("Sample","Other Club",null,List.of("TUL")))),DATE,s);
        assertEquals(0,p.preview().valid()); assertEquals(List.of(id),p.preview().rows().getFirst().existingAthleteIds());
    }
    @Test void rejectsBadData() {
        var p=plan(new Batch(Arrays.asList(null,row("Sample","Club",new BigDecimal("28.1234"),List.of("UNKNOWN")))),DATE,EMPTY);
        assertEquals(2,p.preview().invalid());
        assertThrows(ApiException.class,()->plan(new Batch(List.of()),DATE,EMPTY));
    }
}
