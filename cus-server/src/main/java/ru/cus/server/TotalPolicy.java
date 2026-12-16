package ru.cus.server;

import java.math.BigDecimal;
import java.util.*;
import static ru.cus.server.RegistryService.*;
import static ru.cus.server.CategoryRuleEngine.*;

final class TotalPolicy {
    private TotalPolicy() {}
    static BigDecimal effectiveWeight(Athlete a) {
        return a.measuredWeight()!=null?a.measuredWeight():a.declaredWeight();
    }
    static String exclusion(Athlete a, Entry e, boolean enabled) {
        if(a.status()!=AthleteStatus.ACTIVE) return "ATHLETE_"+a.status();
        if(e.status()!=EntryStatus.REGISTERED && e.status()!=EntryStatus.ADMITTED) return "ENTRY_"+e.status();
        if(a.medicalStatus()==MedicalStatus.NOT_ADMITTED) return "MEDICAL_NOT_ADMITTED";
        return enabled?null:"DISCIPLINE_DISABLED";
    }
    static List<String> warnings(RuleInput r,Athlete a,boolean sparring) {
        List<String> out=new ArrayList<>();
        if(r.sex()!=a.sex()) out.add("SEX_MISMATCH");
        if(a.age()<r.ageMin() || a.age()>r.ageMax()) out.add("AGE_MISMATCH");
        if(!a.technicalRank().inRange(r.rankMin(),r.rankMax())) out.add("RANK_MISMATCH");
        if(sparring) {
            var w=effectiveWeight(a);
            if(w==null) out.add("MISSING_WEIGHT");
            else if((r.weightMin()!=null && w.compareTo(r.weightMin())<=0) || (r.weightMax()!=null && w.compareTo(r.weightMax())>0)) out.add("WEIGHT_MISMATCH");
        }
        return List.copyOf(out);
    }
    static String reason(String text) {
        if(text==null || text.isBlank()) return null;
        if(text.length()>2000 || text.indexOf('\0')>=0) throw ApiException.bad("Reason must contain at most 2000 characters");
        return text.strip();
    }
    static void confirm(List<String> warnings,String reason) {
        if(warnings.contains("MISSING_WEIGHT")) throw ApiException.conflict("Sparring weight is missing");
        if(!warnings.isEmpty() && reason==null) throw ApiException.conflict("Category mismatch; explicit overrideReason required: "+String.join(", ",warnings));
    }
    static void checkApproval(int count) {
        if(count<2) throw ApiException.conflict("A category must contain at least two eligible entries before approval");
    }
}
