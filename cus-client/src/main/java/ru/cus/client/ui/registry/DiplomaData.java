package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

record DiplomaData(UUID id,String signature,String group,String age,String program,String division,List<Prize> prizes) {
    record Prize(String key,String name,String award,int place) {
        @Override public String toString(){return place==0?name:place+"   ·   "+name;}
    }
    static String group(String sex,int lo,int hi){
        if(!Set.of("MALE","FEMALE").contains(sex))return "";
        boolean m="MALE".equals(sex);
        return switch(lo+"-"+hi){
            case "6-7","8-9" -> m?"СРЕДИ МАЛЬЧИКОВ":"СРЕДИ ДЕВОЧЕК";
            case "10-11","12-13" -> m?"СРЕДИ ЮНОШЕЙ":"СРЕДИ ДЕВУШЕК";
            case "14-17" -> m?"СРЕДИ ЮНИОРОВ":"СРЕДИ ЮНИОРОК";
            default -> "";
        };
    }
    static boolean ready(JsonNode h){return Set.of("COMPLETED","SUBMITTED").contains(h.path("status").asText());}
    static String kg(JsonNode n){return n.decimalValue().stripTrailingZeros().toPlainString()+" КГ";}
    static DiplomaData read(JsonNode v,JsonNode results,String code){
        var h=v.path("bracket");var p=v.path("categoryParameters");
        if(!ready(h)||!results.path("mainComplete").asBoolean()||!results.path("unresolvedTies").isEmpty())
            throw new IllegalArgumentException("Проверьте итоговые места в пульке.");
        var people=new HashMap<String,JsonNode>();
        for(var s:v.path("slots"))if(s.hasNonNull("entryId"))people.put(s.get("entryId").asText(),s.path("athlete"));
        var medals=new ArrayList<Prize>();var seen=new HashSet<String>();
        for(var place:results.path("places")){
            int n=place.path("place").asInt();
            if(n<1||n>3)continue;
            String id=place.path("entryId").asText();
            var a=people.get(id);
            if(a==null||!seen.add(id))throw new IllegalArgumentException("Проверьте состав пульки.");
            String name=(a.path("lastName").asText("")+" "+a.path("firstName").asText("")).strip().toUpperCase(Locale.ROOT);
            medals.add(new Prize(id,name,"ЗА "+n+" МЕСТО",n));
        }
        medals.sort(Comparator.comparingInt(Prize::place).thenComparing(Prize::key));
        int count=Math.min(people.size(),"OLYMPIC".equals(h.path("format").asText())&&!h.path("thirdPlaceMatch").asBoolean()?4:3);
        if(count<2||medals.size()!=count)throw new IllegalArgumentException("Состав призёров неполный.");
        for(int i=0;i<count;i++)if(medals.get(i).place()!=Math.min(i+1,3))throw new IllegalArgumentException("Проверьте места.");
        int lo=p.path("ageMin").asInt(),hi=p.path("ageMax").asInt();
        var rank=CategoryForms.rankRange(p.path("rankMin").asText(),p.path("rankMax").asText()).toUpperCase(Locale.ROOT);
        boolean spar="SPARRING".equals(code);
        if(!spar&&!"TUL".equals(code))throw new IllegalArgumentException("Неизвестная дисциплина.");
        if(spar)rank+="   ·   "+(p.path("weightMax").isNumber()?"ДО "+kg(p.get("weightMax")):
                p.path("weightMin").isNumber()?"СВЫШЕ "+kg(p.get("weightMin")):"БЕЗ ОГРАНИЧЕНИЯ ВЕСА");
        StringBuilder key=new StringBuilder(h.path("categoryRevisionId").asText());
        for(var m:v.path("matches"))key.append('/').append(m.path("acceptedAttemptId").asText());
        return new DiplomaData(UUID.fromString(h.path("id").asText()),key.toString(),group(p.path("sex").asText(),lo,hi),
                lo+(lo==hi?"":"–"+hi)+" ЛЕТ",spar?"СПАРРИНГ":"ТУЛЬ",rank,List.copyOf(medals));
    }
}
