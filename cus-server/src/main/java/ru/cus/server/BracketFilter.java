package ru.cus.server;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import ru.cus.server.RegistryService.Sex;
import ru.cus.server.BracketEngine.Format;
import ru.cus.server.BracketService.Status;

/** Filters against the immutable category revision of each bracket, not the live category. */
record BracketFilter(UUID categoryId, UUID disciplineId, Integer ageMin, Integer ageMax,
                     Sex sex, Status status, Format format, boolean includeCancelled, UUID matId, Boolean assigned) {
    BracketFilter(UUID categoryId, UUID disciplineId, Integer ageMin, Integer ageMax, Sex sex, Status status, Format format, boolean includeCancelled) {
        this(categoryId,disciplineId,ageMin,ageMax,sex,status,format,includeCancelled,null,null);
    }
    BracketFilter {
        if (matId!=null && Boolean.FALSE.equals(assigned)) throw ApiException.bad("matId conflicts with assigned=false");
        // Same age validation as totals.
        new TotalFilter(disciplineId, ageMin, ageMax, sex);
    }

    record Where(String sql, List<Object> args) {}

    Where where() {
        var clauses = new ArrayList<String>();
        var args = new ArrayList<Object>();
        if (status != null) { clauses.add("b.status = ?::bracket_status"); args.add(status.name()); }
        else if (!includeCancelled) { clauses.add("b.status <> 'CANCELLED'"); }
        if (categoryId != null) { clauses.add("b.category_id = ?"); args.add(categoryId); }
        if (disciplineId != null) { clauses.add("r.discipline_id = ?"); args.add(disciplineId); }
        if (ageMin != null) { clauses.add("(r.parameters->>'ageMax')::integer >= ?"); args.add(ageMin); }
        if (ageMax != null) { clauses.add("(r.parameters->>'ageMin')::integer <= ?"); args.add(ageMax); }
        if (sex != null) { clauses.add("r.parameters->>'sex' = ?"); args.add(sex.name()); }
        if (format != null) { clauses.add("b.format = ?::bracket_format"); args.add(format.name()); }
        if (matId != null) { clauses.add("b.mat_id = ?"); args.add(matId); }
        if (assigned != null) clauses.add(assigned ? "b.mat_id IS NOT NULL" : "b.mat_id IS NULL");
        return new Where(clauses.isEmpty() ? "" : " WHERE " + String.join(" AND ", clauses), List.copyOf(args));
    }
}
