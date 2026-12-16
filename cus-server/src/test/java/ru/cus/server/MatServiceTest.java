package ru.cus.server;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.BracketService.Status;

class MatServiceTest {
    @Test void queueMustBeExactPermutation(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        MatService.validateOrder(List.of(a,b),List.of(b,a));
        MatService.validateOrder(List.of(),List.of());
        assertThrows(ApiException.class,()->MatService.validateOrder(List.of(a,b),List.of(a,a)));
        assertThrows(ApiException.class,()->MatService.validateOrder(List.of(a,b),List.of(a)));
        assertThrows(ApiException.class,()->MatService.validateOrder(List.of(a,b),List.of(a,UUID.randomUUID())));
        assertThrows(ApiException.class,()->MatService.validateOrder(List.of(a,b),null));
    }
    @Test void assignmentRespectsStatusAndRevision(){
        for(var s:List.of(Status.READY,Status.IN_PROGRESS,Status.COMPLETED))MatService.requireAssignable(s,true,false);
        MatService.requireAssignable(Status.IN_PROGRESS,false,false);
        MatService.requireAssignable(Status.SUBMITTED,false,true);
        assertThrows(ApiException.class,()->MatService.requireAssignable(Status.READY,false,false));
        assertThrows(ApiException.class,()->MatService.requireAssignable(Status.SUBMITTED,true,false));
        assertThrows(ApiException.class,()->MatService.requireAssignable(Status.CANCELLED,true,false));
        assertThrows(ApiException.class,()->MatService.requireAssignable(Status.READY,true,true));
    }
    @Test void matNameValidation(){
        assertEquals("Mat 1",MatService.name(new MatService.MatInput(" Mat 1 ",null)));
        assertThrows(ApiException.class,()->MatService.name(new MatService.MatInput(" ",true)));
        assertThrows(ApiException.class,()->MatService.name(new MatService.MatInput("x".repeat(121),true)));
        assertThrows(ApiException.class,()->MatService.name(null));
    }
    @Test void matFiltersCombineWithExistingFilters(){
        UUID mat=UUID.randomUUID();
        var w=new BracketFilter(null,null,8,9,null,Status.READY,null,false,mat,true).where();
        assertTrue(w.sql().contains("b.mat_id = ? AND b.mat_id IS NOT NULL"));
        assertEquals(List.of("READY",8,9,mat),w.args());
        assertTrue(new BracketFilter(null,null,null,null,null,null,null,false,null,false).where().sql().contains("b.mat_id IS NULL"));
        assertThrows(ApiException.class,()->new BracketFilter(null,null,null,null,null,null,null,false,mat,false));
    }
}
