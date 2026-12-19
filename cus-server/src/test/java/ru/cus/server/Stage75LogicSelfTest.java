package ru.cus.server;

import java.util.*;

public final class Stage75LogicSelfTest {
    public static void main(String[] args) {
        UUID finalBout=UUID.randomUUID(), firstBout=UUID.randomUUID(), secondBout=UUID.randomUUID(), running=UUID.randomUUID(), fresh=UUID.randomUUID();
        var items=new ArrayList<>(List.of(
            new MatFightOrder.Item(finalBout,3,1,7,false),
            new MatFightOrder.Item(firstBout,1,2,1,false),
            new MatFightOrder.Item(secondBout,1,3,2,false),
            new MatFightOrder.Item(running,2,1,3,true)));
        check(MatFightOrder.order(items,null).equals(List.of(running,firstBout,secondBout,finalBout)), "default low round priority");
        check(MatFightOrder.order(items,finalBout).equals(List.of(running,finalBout,firstBout,secondBout)), "star priority");
        items.add(new MatFightOrder.Item(fresh,1,1,1,false));
        check(MatFightOrder.order(items,null).equals(List.of(running,fresh,firstBout,secondBout,finalBout)), "new ready by default priority");
        check(MatFightOrder.round(BracketEngine.Stage.BRONZE,null,3)==3,"bronze");
        check(MatFightOrder.round(BracketEngine.Stage.TIEBREAK,2,3)==5,"tiebreak");
        UUID mat=UUID.randomUUID();
        AccessPolicy.authorize(AccessPolicy.Role.SECRETARY,AccessPolicy.Scope.RECOVERY,null,null);
        AccessPolicy.authorize(AccessPolicy.Role.CHIEF_JUDGE,AccessPolicy.Scope.RECOVERY,null,mat);
        AccessPolicy.authorize(AccessPolicy.Role.ARBITER,AccessPolicy.Scope.RECOVERY,mat,mat);
        guarded(()->AccessPolicy.authorize(AccessPolicy.Role.ARBITER,AccessPolicy.Scope.RECOVERY,mat,UUID.randomUUID()));
        System.out.println("Stage75LogicSelfTest passed");
    }
    private static void guarded(Runnable f){try{f.run();throw new AssertionError("Operation must fail");}catch(ApiException expected){}}
    private static void check(boolean b,String description){if(!b)throw new AssertionError(description);}
}
