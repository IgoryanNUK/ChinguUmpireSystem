package ru.cus.server;

import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.RegistryService.*;
import static ru.cus.server.CategoryRuleEngine.*;

class TotalFilterTest {
    private static final UUID TUL=UUID.randomUUID(), SPARRING=UUID.randomUUID(), ID=UUID.randomUUID();
    private static Athlete athlete(int age,Sex sex) {
        return new Athlete(ID,"Test","Athlete",null,LocalDate.of(2018,1,1),age,sex,
                TechnicalRank.GUP_10,null,null,null,ID,null,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE,null,null,"Club",null);
    }
    private static RuleInput rule(int min,int max,Sex sex) {
        return new RuleInput("Test",sex,min,max,TechnicalRank.GUP_10,TechnicalRank.GUP_9,null,null,null);
    }
    @Test void combinedAthleteFilters() {
        var f=new TotalFilter(TUL,8,9,Sex.MALE);
        assertEquals(true,f.includesAthlete(TUL,athlete(8,Sex.MALE)));
        assertEquals(true,f.includesAthlete(TUL,athlete(9,Sex.MALE)));
        assertEquals(false,f.includesAthlete(TUL,athlete(7,Sex.MALE)));
        assertEquals(false,f.includesAthlete(TUL,athlete(10,Sex.MALE)));
        assertEquals(false,f.includesAthlete(TUL,athlete(8,Sex.FEMALE)));
        assertEquals(false,f.includesAthlete(SPARRING,athlete(8,Sex.MALE)));
    }
    @Test void categoryOverlapAndWholeRange() {
        var f=new TotalFilter(TUL,8,9,Sex.MALE);
        assertEquals(true,f.includesCategory(TUL,rule(6,8,Sex.MALE)));
        assertEquals(true,f.includesCategory(TUL,rule(9,13,Sex.MALE)));
        assertEquals(true,f.includesCategory(TUL,rule(6,13,Sex.MALE)));
        assertEquals(false,f.includesCategory(TUL,rule(10,13,Sex.MALE)));
        assertEquals(false,f.includesCategory(TUL,rule(6,7,Sex.MALE)));
        assertEquals(false,f.includesCategory(TUL,rule(8,9,Sex.FEMALE)));
        assertEquals(false,f.includesCategory(SPARRING,rule(8,9,Sex.MALE)));
    }
    @Test void optionalBoundsAndUnfilteredRequests() {
        var all=TotalFilter.forDiscipline(null);
        assertEquals(true,all.includesAthlete(TUL,athlete(12,Sex.FEMALE)));
        assertEquals(true,all.includesCategory(SPARRING,rule(12,13,Sex.MALE)));
        var min=new TotalFilter(null,12,null,null);
        assertEquals(false,min.includesAthlete(TUL,athlete(11,Sex.FEMALE)));
        assertEquals(true,min.includesCategory(TUL,rule(10,12,Sex.FEMALE)));
        var max=new TotalFilter(null,null,9,null);
        assertEquals(true,max.includesAthlete(TUL,athlete(9,Sex.FEMALE)));
        assertEquals(false,max.includesCategory(TUL,rule(10,12,Sex.FEMALE)));
    }
    @Test void invalidRanges() {
        assertThrows(ApiException.class,()->new TotalFilter(null,10,9,null));
        assertThrows(ApiException.class,()->new TotalFilter(null,-1,null,null));
        assertThrows(ApiException.class,()->new TotalFilter(null,null,121,null));
        assertThrows(ApiException.class,()->new TotalFilter(null,121,null,null));
        assertThrows(ApiException.class,()->new TotalFilter(null,null,-1,null));
    }
}
