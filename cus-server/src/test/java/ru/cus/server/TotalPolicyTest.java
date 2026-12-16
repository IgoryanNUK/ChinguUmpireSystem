package ru.cus.server;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.RegistryService.*;
import static ru.cus.server.CategoryRuleEngine.*;

class TotalPolicyTest {
    private static final UUID ID=UUID.randomUUID();
    private static Athlete athlete(String declared,String measured,TechnicalRank rank,int age,Sex sex,MedicalStatus medical,AthleteStatus status) {
        return new Athlete(ID,"Test","Athlete",null,LocalDate.of(2018,1,1),age,sex,rank,null,declared==null?null:new BigDecimal(declared),measured==null?null:new BigDecimal(measured),ID,null,medical,status,null,null,"Club",null);
    }
    private static RuleInput rule() {return new RuleInput("Test",Sex.MALE,8,9,TechnicalRank.GUP_10,TechnicalRank.GUP_9,new BigDecimal("20"),new BigDecimal("23"),null);}
    @Test void weightAndRank() {
        var a=athlete("24","23",TechnicalRank.BEGINNER,8,Sex.MALE,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE);
        assertEquals(new BigDecimal("23"),TotalPolicy.effectiveWeight(a));
        assertEquals(List.of(),TotalPolicy.warnings(rule(),a,true));
        var lower=athlete("20",null,TechnicalRank.GUP_9,9,Sex.MALE,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE);
        assertEquals(List.of("WEIGHT_MISMATCH"),TotalPolicy.warnings(rule(),lower,true));
        assertEquals(List.of(),TotalPolicy.warnings(rule(),lower,false));
    }
    @Test void overridesAndMissingWeight() {
        var a=athlete("25",null,TechnicalRank.GUP_8,10,Sex.FEMALE,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE);
        var warnings=TotalPolicy.warnings(rule(),a,true);
        assertEquals(List.of("SEX_MISMATCH","AGE_MISMATCH","RANK_MISMATCH","WEIGHT_MISMATCH"),warnings);
        assertThrows(ApiException.class,()->TotalPolicy.confirm(warnings,null));
        TotalPolicy.confirm(warnings,"Explicit decision");
        var missing=athlete(null,null,TechnicalRank.GUP_10,8,Sex.MALE,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE);
        assertThrows(ApiException.class,()->TotalPolicy.confirm(TotalPolicy.warnings(rule(),missing,true),"reason"));
    }
    @Test void eligibilityAndApproval() {
        var a=athlete("21",null,TechnicalRank.GUP_10,8,Sex.MALE,MedicalStatus.UNKNOWN,AthleteStatus.ACTIVE);
        assertEquals(null,TotalPolicy.exclusion(a,new Entry(ID,ID,ID,EntryStatus.REGISTERED),true));
        assertEquals("ENTRY_NO_SHOW",TotalPolicy.exclusion(a,new Entry(ID,ID,ID,EntryStatus.NO_SHOW),true));
        assertThrows(ApiException.class,()->TotalPolicy.checkApproval(1));
        TotalPolicy.checkApproval(2);
    }
}
