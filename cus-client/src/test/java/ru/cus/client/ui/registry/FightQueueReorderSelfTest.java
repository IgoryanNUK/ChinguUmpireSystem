package ru.cus.client.ui.registry;

import java.util.*;

public final class FightQueueReorderSelfTest {
    public static void main(String[] args){
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID(),d=UUID.randomUUID();
        var order=List.of(a,b,c);
        check(FightQueueReorder.move(order,c,a,false,null).equals(List.of(c,a,b)),"move up");
        check(FightQueueReorder.move(order,a,c,true,null).equals(List.of(b,c,a)),"move down");
        check(FightQueueReorder.move(order,c,a,false,a).isEmpty(),"star remains first");
        check(FightQueueReorder.move(order,a,c,true,a).isEmpty(),"star not draggable");
        check(FightQueueReorder.move(order,c,a,true,a).equals(List.of(a,c,b)),"move after star");
        check(FightQueueReorder.move(order,d,a,false,null).isEmpty(),"unavailable source");
        check(FightQueueReorder.move(order,a,b,false,null).isEmpty(),"unchanged");
        LocalFightOrder local=new LocalFightOrder();
        check(local.reconcile(order,null).equals(order),"initial default");
        check(local.set(List.of(c,b,a),order,null),"drag stored locally");
        check(local.reconcile(order,null).equals(List.of(c,b,a)),"poll preserves manual order");
        check(local.reconcile(List.of(d,a,b,c),null).equals(List.of(d,c,b,a)),"new ready inserted by default priority");
        check(local.reconcile(List.of(a,c),null).equals(List.of(c,a)),"unavailable bout removed");
        check(local.reconcile(List.of(a,b,c),null).equals(List.of(b,c,a)),"returning bout has default priority");
        check(local.reconcile(List.of(a,b,c),a).equals(List.of(a,b,c)),"star temporarily pinned");
        check(local.reconcile(List.of(a,b,c),null).equals(List.of(b,c,a)),"unstar restores prior order");
        check(!local.set(List.of(c,b,a),List.of(a,b),null),"stale drop rejected");
        check(!local.set(List.of(c,b,a),order,a),"star stays first");
        check(local.set(List.of(a,c,b),order,a),"drop with pinned star");
        check(local.reconcile(order,a).equals(List.of(a,c,b)),"star and manual order coexist");
        check(new LocalFightOrder().reconcile(order,null).equals(order),"new session forgets order");
        System.out.println("FightQueueReorderSelfTest passed");
    }
    private static void check(boolean b,String description){if(!b)throw new AssertionError(description);}
}
