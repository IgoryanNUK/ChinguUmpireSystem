package ru.cus.client.ui.registry;

import java.util.*;

public final class DiplomaMarksSelfTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        var store=DiplomaMarks.store(UUID.randomUUID());
        try{
            var id=UUID.randomUUID();
            var prizes=new ArrayList<DiplomaData.Prize>();
            for(int i=1;i<=4;i++)prizes.add(new DiplomaData.Prize("e"+i,"Имя "+i,"Приз",Math.min(i,3)));
            var first=new DiplomaData(id,"attempt1","","","","",prizes);
            check(DiplomaMarks.index(store,first)==0);
            for(int i=0;i<4;i++){
                store.putBoolean(DiplomaMarks.key(first,prizes.get(i)),true);
                check(DiplomaMarks.index(store,first)==i+1);
                check(store.get("printed-"+id,"").equals((i+1)+"/4"));
            }
            store.putBoolean(DiplomaMarks.key(first,prizes.get(2)),true);
            check(DiplomaMarks.index(store,first)==4);
            var replay=new DiplomaData(id,"attempt2","","","","",prizes);
            check(DiplomaMarks.index(store,replay)==0);
            check(store.get("printed-"+id,null)==null);
        }finally{store.removeNode();}
        System.out.println("DiplomaMarksSelfTest passed");
    }
}
