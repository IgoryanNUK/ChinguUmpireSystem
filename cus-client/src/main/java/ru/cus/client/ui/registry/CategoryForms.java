package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.scene.control.*;
import ru.cus.client.api.CategoryClient.*;
import java.math.BigDecimal;
import java.util.*;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.registry.RegistrationFields.*;

final class CategoryForms {
    private CategoryForms(){}
    static Parameters parse(JsonNode n){
        return new Parameters(t(n,"name"),t(n,"sex"),n.path("ageMin").asInt(),n.path("ageMax").asInt(),t(n,"rankMin"),t(n,"rankMax"),
                decimal(n,"weightMin"),decimal(n,"weightMax"),uuid(n,"boutRulesId"));
    }
    private static BigDecimal decimal(JsonNode n,String key){return n.path(key).isNumber()?n.path(key).decimalValue():null;}
    static UUID uuid(JsonNode n,String k){String s=t(n,k);return s.isBlank()?null:UUID.fromString(s);}
    static String sexName(String s){return switch(s){case "MALE"->"Мужской";case "FEMALE"->"Женский";default->s;};}
    static String ages(Parameters p){return p.ageMin()==p.ageMax()?p.ageMin()+"":p.ageMin()+"–"+p.ageMax();}
    static String ranksLabel(Parameters p){return p.rankMin().equals(p.rankMax())?rankLabel(p.rankMin()):rankLabel(p.rankMin())+" — "+rankLabel(p.rankMax());}
    static String num(BigDecimal n){return n==null?"":n.stripTrailingZeros().toPlainString();}
    static String weights(Parameters p){
        if(p.weightMin()==null&&p.weightMax()==null)return "Без ограничений";
        if(p.weightMin()==null)return "До "+num(p.weightMax())+" кг";
        if(p.weightMax()==null)return "Свыше "+num(p.weightMin())+" кг";
        return "Свыше "+num(p.weightMin())+" до "+num(p.weightMax())+" кг";
    }
    static int intField(String s,String title,int min,int max){try{int n=Integer.parseInt(s.strip());if(n<min||n>max)throw new NumberFormatException();return n;}catch(NumberFormatException e){throw new IllegalArgumentException(title+": "+min+"–"+max+".");}}
    static int rankLevel(String s){return s.equals("BEGINNER")?1:s.startsWith("GUP_")?11-Integer.parseInt(s.substring(4)):10+Integer.parseInt(s.substring(4));}
    static boolean overlap(Parameters a,Parameters b){return a.sex().equals(b.sex())&&a.ageMin()<=b.ageMax()&&b.ageMin()<=a.ageMax()&&rankLevel(a.rankMin())<=rankLevel(b.rankMax())&&rankLevel(b.rankMin())<=rankLevel(a.rankMax())&&(a.weightMax()==null||b.weightMin()==null||a.weightMax().compareTo(b.weightMin())>0)&&(b.weightMax()==null||a.weightMin()==null||b.weightMax().compareTo(a.weightMin())>0);}
    record Edited(Parameters parameters,String reason){}
    static Edited edit(CategoryPage page,String title,JsonNode discipline,Parameters initial,List<JsonNode> bouts,boolean reason){
        boolean sparring=t(discipline,"code").equals("SPARRING");
        Parameters p=initial==null?new Parameters("","MALE",0,120,"GUP_10","DAN_9",null,null,null):initial;
        Form f=new Form();
        TextField name=text(p.name()),ageMin=text(Integer.toString(p.ageMin())),ageMax=text(Integer.toString(p.ageMax()));
        var sex=combo(List.of("MALE","FEMALE"),CategoryForms::sexName,p.sex());
        var lo=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,p.rankMin());
        var hi=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,p.rankMax());
        TextField wMin=text(num(p.weightMin())),wMax=text(num(p.weightMax()));wMin.setPromptText("Без нижней границы");wMax.setPromptText("Без верхней границы");
        var choices=new ArrayList<JsonNode>();choices.add(com.fasterxml.jackson.databind.node.NullNode.getInstance());
        bouts.stream().filter(b->t(b,"disciplineId").equals(t(discipline,"id"))).forEach(choices::add);
        var selected=choices.stream().filter(b->!b.isNull()&&Objects.equals(id(b),p.boutRulesId())).findFirst().orElse(choices.getFirst());
        var bout=combo(choices,b->b.isNull()?"Не задан":t(b,"name"),selected);
        f.add("Название",name);f.add("Пол",sex);f.add("Возраст от (включ.)",ageMin);f.add("Возраст до (включ.)",ageMax);f.add("Квалификация от",lo);f.add("Квалификация до",hi);
        if(sparring){f.add("Вес свыше, кг",wMin);f.add("Вес до (включ.), кг",wMax);f.add("Регламент боя",bout);}
        TextArea why=new TextArea();why.setPromptText("Обязательно при отклонении от границ");why.setWrapText(true);why.setPrefRowCount(2);
        if(reason)f.add("Причина",why);
        return page.modal(title,f,()->{
            int min=intField(ageMin.getText(),"Возраст от",0,120),max=intField(ageMax.getText(),"Возраст до",0,120);
            if(min>max||rankLevel(lo.getValue())>rankLevel(hi.getValue()))throw new IllegalArgumentException("Проверьте границы возраста и квалификации.");
            BigDecimal a=sparring?weight(wMin.getText()):null,b=sparring?weight(wMax.getText()):null;
            if(a!=null&&b!=null&&a.compareTo(b)>=0)throw new IllegalArgumentException("Верхняя граница веса должна быть больше нижней.");
            String n=required(name.getText(),"название");if(n.length()>300)throw new IllegalArgumentException("Название до 300 символов.");
            return new Edited(new Parameters(n,sex.getValue(),min,max,lo.getValue(),hi.getValue(),a,b,sparring&&!bout.getValue().isNull()?id(bout.getValue()):null),reason?nullable(why.getText()):null);
        });
    }
}
