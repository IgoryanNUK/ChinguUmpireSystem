package ru.cus.client.ui.registry;

import java.math.BigDecimal;
import java.util.*;
import ru.cus.client.api.CategoryClient.Parameters;
import static ru.cus.client.ui.registry.CategoryForms.*;

public final class CategoryWorkflowSelfTest {
    public static void main(String[] args) {
        var ranks=List.of(new RankBand("GUP_10","GUP_9"),new RankBand("GUP_8","GUP_7"),new RankBand("GUP_6","GUP_5"));
        var weights=weightsFromBounds("24; 26; 30; 35",true);
        var rules=crossRules("","MALE",10,11,ranks,weights,null,true);
        check(rules.size()==15,"cross product");
        check(rules.getFirst().name().contains("10–9 гып")&&rules.getFirst().name().contains("до 24 кг"),"first name");
        check(rules.get(4).weightMax()==null&&rules.get(4).weightMin().compareTo(new BigDecimal("35"))==0,"open endpoint");
        check(rules.get(5).rankMin().equals("GUP_8")&&rules.get(5).weightMin()==null,"second rank restarts weights");
        for(int i=0;i<rules.size();i++)for(int j=0;j<i;j++)check(!overlap(rules.get(i),rules.get(j)),"no overlapping rules");
        var merged=combinedRange(rules.getFirst(),rules.get(5),true);
        check(merged.rankMin().equals("GUP_10")&&merged.rankMax().equals("GUP_7")&&merged.name().contains("10–7 гып"),"rank merge");
        check(combinedRange(rules.getFirst(),rules.get(4),true).weightMax()==null,"unbounded union");
        check(crossRules("","FEMALE",8,9,ranks,List.of(new WeightBand(null,null)),null,false).size()==3,"tul rank groups");
        check(crossRules("Группа","MALE",10,11,ranks,weights,null,true).stream().map(Parameters::name).distinct().count()==15,"custom prefix unique");
        rejects(()->weightsFromBounds("24;24",false));rejects(()->weightsFromBounds("24;",true));rejects(()->new RankBand("GUP_7","GUP_10"));
        var selection=List.of(new AthleteBounds(10,"MALE","BEGINNER",new BigDecimal("34.2")),new AthleteBounds(12,"MALE","GUP_7",new BigDecimal("48")));
        var inferred=infer(selection,"SPARRING",null,null);
        check(inferred.ageMin()==10&&inferred.ageMax()==12&&inferred.rankMin().equals("GUP_10")&&inferred.rankMax().equals("GUP_7")&&inferred.weightMin()==null&&inferred.weightMax().compareTo(new BigDecimal("48"))==0,"selection bounds");
        check(inferred.name().equals("Массоги · М, 10–12 лет · 10–7 гып · до 48 кг"),"automatic title");
        check(infer(selection,"TUL",null,null).weightMax()==null,"tul no weight");
        rejects(()->infer(List.of(new AthleteBounds(10,"MALE","GUP_10",null)),"SPARRING",null,null));
        rejects(()->infer(List.of(selection.getFirst(),new AthleteBounds(12,"FEMALE","GUP_7",null)),"TUL",null,null));
        System.out.println("CategoryWorkflowSelfTest passed");
    }
    private static void rejects(Runnable r){try{r.run();throw new AssertionError("Expected validation");}catch(IllegalArgumentException ex){}}
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
