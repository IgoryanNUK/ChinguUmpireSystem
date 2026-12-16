package ru.cus.server;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.RegistryService.*;
import static ru.cus.server.CategoryRuleEngine.*;
import static ru.cus.server.TechnicalRank.*;

class CategoryRuleServiceTest {
    private static BigDecimal kg(String n) { return n==null?null:new BigDecimal(n); }
    private static RuleInput rule(TechnicalRank min,TechnicalRank max,String lo,String hi) { return new RuleInput("test",Sex.MALE,8,9,min,max,kg(lo),kg(hi),null); }
    @Test void boundariesAndBeginner() {
        var a=rule(GUP_10,GUP_10,null,"23"); var b=rule(BEGINNER,GUP_10,"23","26");
        assertFalse(overlaps(a,b));
        assertTrue(matches(a,Sex.MALE,8,BEGINNER,kg("23"),true));
        assertFalse(matches(b,Sex.MALE,8,GUP_10,kg("23"),true));
        assertTrue(matches(b,Sex.MALE,9,GUP_10,kg("23.001"),true));
        assertFalse(matches(b,Sex.FEMALE,9,GUP_10,kg("24"),true));
        assertFalse(matches(b,Sex.MALE,10,GUP_10,kg("24"),true));
        assertTrue(matches(rule(GUP_6,DAN_9,"38",null),Sex.MALE,8,DAN_9,kg("38.001"),true));
        assertFalse(matches(a,Sex.MALE,8,BEGINNER,null,true));
        assertTrue(matches(rule(GUP_10,GUP_10,null,null),Sex.MALE,8,BEGINNER,null,false));
    }
    @Test void validatesRuleSets() {
        assertEquals(2,validateSet(List.of(rule(GUP_10,GUP_10,null,"23"),rule(GUP_10,GUP_10,"23","26")),"SPARRING").size());
        assertThrows(ApiException.class,()->validateSet(List.of(rule(BEGINNER,BEGINNER,null,"23"),rule(GUP_10,GUP_10,null,"26")),"SPARRING"));
        assertThrows(ApiException.class,()->validateSet(List.of(rule(GUP_6,GUP_9,null,null)),"TUL"));
        assertThrows(ApiException.class,()->validateSet(List.of(rule(GUP_10,GUP_10,null,"23")),"TUL"));
        assertThrows(ApiException.class,()->validateSet(List.of(rule(GUP_10,GUP_10,"23","23")),"SPARRING"));
        assertThrows(ApiException.class,()->validateSet(List.of(rule(GUP_10,GUP_10,null,"23.0001")),"SPARRING"));
    }
    @Test void distributionUsesMeasuredWeightAndExcludesWithdrawn() {
        UUID d=UUID.randomUUID(), club=UUID.randomUUID();
        var discipline=new TournamentService.Discipline(d,"SPARRING","Sparring","INDIVIDUAL",true);
        var low=new Rule(UUID.randomUUID(),d,"low",Sex.MALE,8,9,GUP_10,GUP_10,null,kg("23"),null,true);
        var high=new Rule(UUID.randomUUID(),d,"high",Sex.MALE,8,9,GUP_10,GUP_10,kg("23"),kg("26"),null,true);
        var a=athlete(club,"22","24",AthleteStatus.ACTIVE); var b=athlete(club,null,null,AthleteStatus.ACTIVE); var c=athlete(club,"22",null,AthleteStatus.WITHDRAWN);
        var p=CategoryRuleService.distribute(List.of(a,b,c),List.of(entry(a,d),entry(b,d),entry(c,d)),List.of(discipline),List.of(low,high));
        assertEquals(3,p.totalEntries()); assertEquals(1,p.assigned()); assertEquals(1,p.singleCategories());
        assertEquals(high.id(),p.categories().getFirst().rule().id());
        assertEquals("MISSING_WEIGHT",p.unassigned().getFirst().reason()); assertEquals("ATHLETE_WITHDRAWN",p.excluded().getFirst().reason());
        var ambiguous=CategoryRuleService.distribute(List.of(a),List.of(entry(a,d)),List.of(discipline),List.of(high,new Rule(UUID.randomUUID(),d,"other",Sex.MALE,8,9,GUP_10,GUP_10,kg("23"),null,null,true)));
        assertEquals("AMBIGUOUS_RULES",ambiguous.unassigned().getFirst().reason());
    }
    private static Athlete athlete(UUID club,String declared,String measured,AthleteStatus status) {
        return new Athlete(UUID.randomUUID(),"Test","Name",null,LocalDate.of(2018,1,1),8,Sex.MALE,BEGINNER,null,kg(declared),kg(measured),club,null,MedicalStatus.UNKNOWN,status,null,null,"Club",null);
    }
    private static Entry entry(Athlete a,UUID d) { return new Entry(UUID.randomUUID(),a.id(),d,EntryStatus.REGISTERED); }
}
