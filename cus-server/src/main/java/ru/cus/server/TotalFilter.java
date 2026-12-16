package ru.cus.server;

import java.util.UUID;
import ru.cus.server.RegistryService.Athlete;
import ru.cus.server.RegistryService.Sex;
import ru.cus.server.CategoryRuleEngine.RuleInput;

/** Optional scope for totals. Categories are selected whole; generation selects individual entries. */
public record TotalFilter(UUID disciplineId, Integer ageMin, Integer ageMax, Sex sex) {
    public TotalFilter {
        if ((ageMin != null && (ageMin < 0 || ageMin > 120))
                || (ageMax != null && (ageMax < 0 || ageMax > 120))
                || (ageMin != null && ageMax != null && ageMin > ageMax)) {
            throw ApiException.bad("Invalid age filter: expected 0 <= ageMin <= ageMax <= 120");
        }
    }

    static TotalFilter forDiscipline(UUID disciplineId) {
        return new TotalFilter(disciplineId, null, null, null);
    }

    private boolean matchesDiscipline(UUID id) {
        return disciplineId == null || disciplineId.equals(id);
    }

    boolean includesAthlete(UUID discipline, Athlete athlete) {
        return matchesDiscipline(discipline)
                && (sex == null || sex == athlete.sex())
                && (ageMin == null || athlete.age() >= ageMin)
                && (ageMax == null || athlete.age() <= ageMax);
    }

    boolean includesCategory(UUID discipline, RuleInput parameters) {
        return matchesDiscipline(discipline)
                && (sex == null || sex == parameters.sex())
                && (ageMin == null || parameters.ageMax() >= ageMin)
                && (ageMax == null || parameters.ageMin() <= ageMax);
    }
}
