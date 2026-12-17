package ru.cus.client.api;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import static ru.cus.client.api.TournamentModels.*;
public final class TournamentModelsSelfTest {
    public static void main(String[] args) {
        LocalDate date=LocalDate.of(2026,12,20); UUID id=UUID.randomUUID();
        Draft d=new Draft("  Кубок  ",date,null,null,null,null,null);
        check(d.name().equals("Кубок") && d.endDate().equals(date) && d.ageReferenceDate().equals(date));
        fail(()->new Draft(" ",date,null,null,null,null,null));
        fail(()->new Draft("x",null,null,null,null,null,null));
        fail(()->new Draft("x",date,date.minusDays(1),null,null,null,null));
        fail(()->new Draft("x".repeat(301),date,null,null,null,null,null));
        fail(()->new Draft("x",date,null,null,"x".repeat(501),null,null));
        Tournament ready=new Tournament(id,"Кубок",date,date,date,"","","ACTIVE","READY");
        Tournament failed=new Tournament(UUID.randomUUID(),"Ошибка",date,date,date,"","","DRAFT","FAILED");
        Tournament archived=new Tournament(UUID.randomUUID(),"Архив",date,date,date,"","","ARCHIVED","READY");
        check(ready.canOpen() && !failed.canOpen() && !archived.canOpen());
        check(new Snapshot(List.of(ready,failed),null,List.of()).active()==null);
        check(new Snapshot(List.of(ready,failed),id,List.of()).active()==ready);
        System.out.println("TournamentModelsSelfTest passed");
    }
    private static void check(boolean value){if(!value)throw new AssertionError();}
    private static void fail(Runnable op){try{op.run();throw new AssertionError("Expected validation error");}catch(IllegalArgumentException expected){}}
}
