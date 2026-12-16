package ru.cus.server;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.BracketEngine.Format;
import static ru.cus.server.BracketService.Status;
import static ru.cus.server.RegistryService.Sex;

class BracketFilterTest {
    @Test void defaultExcludesCancelledAndHistoryIncludesAll() {
        var defaults = new BracketFilter(null,null,null,null,null,null,null,false).where();
        assertEquals(" WHERE b.status <> 'CANCELLED'", defaults.sql());
        assertTrue(defaults.args().isEmpty());
        assertEquals("", new BracketFilter(null,null,null,null,null,null,null,true).where().sql());
    }
    @Test void explicitCancelledStatusOverridesDefault() {
        var where = new BracketFilter(null,null,null,null,null,Status.CANCELLED,null,false).where();
        assertEquals(" WHERE b.status = ?::bracket_status",where.sql());
        assertEquals(List.of("CANCELLED"),where.args());
    }
    @Test void allFiltersUseRevisionAndBoundParameters() {
        UUID cat=UUID.randomUUID(), disc=UUID.randomUUID();
        var where = new BracketFilter(cat,disc,8,9,Sex.MALE,Status.READY,Format.ROUND,false).where();
        assertEquals(" WHERE b.status = ?::bracket_status AND b.category_id = ? AND r.discipline_id = ? AND (r.parameters->>'ageMax')::integer >= ? AND (r.parameters->>'ageMin')::integer <= ? AND r.parameters->>'sex' = ? AND b.format = ?::bracket_format",where.sql());
        assertEquals(List.of("READY",cat,disc,8,9,"MALE","ROUND"),where.args());
    }
    @Test void validatesAgeAndSupportsOpenRanges() {
        assertThrows(ApiException.class,()->new BracketFilter(null,null,12,8,null,null,null,false));
        assertThrows(ApiException.class,()->new BracketFilter(null,null,-1,null,null,null,null,false));
        assertThrows(ApiException.class,()->new BracketFilter(null,null,null,121,null,null,null,false));
        assertEquals(List.of(10),new BracketFilter(null,null,10,null,null,null,null,false).where().args());
        assertEquals(List.of(9),new BracketFilter(null,null,null,9,null,null,null,false).where().args());
    }
}
