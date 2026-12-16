package ru.cus.server;

import java.math.BigDecimal;
import java.util.*;
import static ru.cus.server.RegistryService.*;

/** Deterministic matching; no database or document parsing. */
public final class CategoryRuleEngine {
    private CategoryRuleEngine() {}
    public record RuleInput(String name, Sex sex, Integer ageMin, Integer ageMax,
                            TechnicalRank rankMin, TechnicalRank rankMax,
                            BigDecimal weightMin, BigDecimal weightMax, UUID boutRulesId) {}
    public record Rule(UUID id, UUID disciplineId, String name, Sex sex, int ageMin, int ageMax,
                       TechnicalRank rankMin, TechnicalRank rankMax, BigDecimal weightMin,
                       BigDecimal weightMax, UUID boutRulesId, boolean enabled) {
        RuleInput input() { return new RuleInput(name,sex,ageMin,ageMax,rankMin,rankMax,weightMin,weightMax,boutRulesId); }
    }
    static RuleInput validate(RuleInput r, String discipline) {
        if (r == null || r.name() == null || r.name().isBlank() || r.name().length()>300 || r.name().indexOf('\0')>=0)
            throw ApiException.bad("Rule name is required (max 300 characters)");
        if (r.sex()==null || r.ageMin()==null || r.ageMax()==null || r.ageMin()<0 || r.ageMax()>120 || r.ageMin()>r.ageMax())
            throw ApiException.bad("Invalid sex or age range: " + r.name());
        if (r.rankMin()==null || r.rankMax()==null || r.rankMin().level()>r.rankMax().level())
            throw ApiException.bad("Invalid rank range: " + r.name());
        BigDecimal lo=RegistryService.weight(r.weightMin()), hi=RegistryService.weight(r.weightMax());
        if (lo!=null && hi!=null && lo.compareTo(hi)>=0) throw ApiException.bad("Invalid weight range: " + r.name());
        if ("TUL".equals(discipline) && (lo!=null || hi!=null)) throw ApiException.bad("TUL cannot have weight boundaries");
        if (!"SPARRING".equals(discipline) && !"TUL".equals(discipline)) throw ApiException.bad("Unsupported discipline");
        return new RuleInput(r.name().strip(),r.sex(),r.ageMin(),r.ageMax(),r.rankMin(),r.rankMax(),lo,hi,r.boutRulesId());
    }
    static boolean overlaps(RuleInput a, RuleInput b) {
        return a.sex()==b.sex() && a.ageMin()<=b.ageMax() && b.ageMin()<=a.ageMax()
            && a.rankMin().level()<=b.rankMax().level() && b.rankMin().level()<=a.rankMax().level()
            && (a.weightMax()==null || b.weightMin()==null || a.weightMax().compareTo(b.weightMin())>0)
            && (b.weightMax()==null || a.weightMin()==null || b.weightMax().compareTo(a.weightMin())>0);
    }
    static List<RuleInput> validateSet(List<RuleInput> raw, String discipline) {
        if (raw==null || raw.size()>2000) throw ApiException.bad("rules must contain 0..2000 records");
        List<RuleInput> rules=new ArrayList<>();
        for (RuleInput r:raw) rules.add(validate(r,discipline));
        for (int i=0;i<rules.size();i++) for(int j=0;j<i;j++)
            if(overlaps(rules.get(i),rules.get(j))) throw ApiException.conflict("Overlapping rules at rows " +(j+1)+" and "+(i+1));
        return List.copyOf(rules);
    }
    static boolean matches(RuleInput rule, Sex sex, int age, TechnicalRank rank, BigDecimal weight, boolean sparring) {
        if (rule.sex()!=sex || age<rule.ageMin() || age>rule.ageMax() || !rank.inRange(rule.rankMin(),rule.rankMax())) return false;
        if (!sparring) return true;
        return weight!=null && (rule.weightMin()==null || weight.compareTo(rule.weightMin())>0)
            && (rule.weightMax()==null || weight.compareTo(rule.weightMax())<=0);
    }
}
