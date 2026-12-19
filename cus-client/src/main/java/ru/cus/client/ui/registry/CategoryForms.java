package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.scene.control.*;
import ru.cus.client.api.CategoryClient.*;
import java.math.BigDecimal;
import java.util.*;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.ui.registry.WorkflowUi.sexShort;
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
    static String ranksLabel(Parameters p){return rankRange(p.rankMin(),p.rankMax());}
    static String rankRange(String lo,String hi){
        if(lo.equals("BEGINNER"))lo="GUP_10";if(hi.equals("BEGINNER"))hi="GUP_10";
        if(lo.equals(hi))return rankLabel(lo);
        if(hi.equals("DAN_9"))return rankLabel(lo)+" и выше";
        if(lo.startsWith("GUP_")&&hi.startsWith("GUP_")||lo.startsWith("DAN_")&&hi.startsWith("DAN_"))return lo.substring(4)+"–"+rankLabel(hi);
        return rankLabel(lo)+" — "+rankLabel(hi);
    }
    static String generatedName(Parameters p,boolean sparring){
        return sexShort(p.sex())+", "+ages(p)+" лет · "+ranksLabel(p)+(sparring?" · "+(p.weightMin()==null&&p.weightMax()==null?"без ограничений веса":shortWeight(p).toLowerCase(Locale.ROOT)):"");
    }
    static String displayName(Parameters p,String code){
        return ("SPARRING".equals(code)?"Массоги":"TUL".equals(code)?"Туль":code)+" · "+generatedName(p,"SPARRING".equals(code));
    }
    static Parameters titled(Parameters p,String code){
        return new Parameters(displayName(p,code),p.sex(),p.ageMin(),p.ageMax(),p.rankMin(),p.rankMax(),p.weightMin(),p.weightMax(),p.boutRulesId());
    }
    record AthleteBounds(int age,String sex,String rank,BigDecimal weight){}
    static Parameters infer(List<AthleteBounds> athletes,String code,String explicitSex,UUID bout){
        if(athletes.isEmpty())throw new IllegalArgumentException("Выберите спортсменов.");
        var genders=athletes.stream().map(AthleteBounds::sex).distinct().toList();
        String sex=genders.size()==1?genders.getFirst():explicitSex;
        if(!List.of("MALE","FEMALE").contains(sex==null?"":sex))throw new IllegalArgumentException("Для смешанного состава выберите пол категории.");
        int ageMin=athletes.stream().mapToInt(AthleteBounds::age).min().orElseThrow(),ageMax=athletes.stream().mapToInt(AthleteBounds::age).max().orElseThrow();
        String lo=athletes.stream().map(AthleteBounds::rank).min(Comparator.comparingInt(CategoryForms::rankLevel)).orElseThrow();
        String hi=athletes.stream().map(AthleteBounds::rank).max(Comparator.comparingInt(CategoryForms::rankLevel)).orElseThrow();
        if(lo.equals("BEGINNER"))lo="GUP_10";if(hi.equals("BEGINNER"))hi="GUP_10";
        BigDecimal upper=null;
        if(code.equals("SPARRING")){
            if(athletes.stream().anyMatch(a->a.weight()==null))throw new IllegalArgumentException("Укажите вес каждого выбранного спортсмена.");
            upper=athletes.stream().map(AthleteBounds::weight).max(Comparator.naturalOrder()).orElseThrow();
        }
        return titled(new Parameters("",sex,ageMin,ageMax,lo,hi,null,upper,code.equals("SPARRING")?bout:null),code);
    }
    static Parameters combinedRange(Parameters target,Parameters source,boolean sparring){
        String lo=rankLevel(target.rankMin())<=rankLevel(source.rankMin())?target.rankMin():source.rankMin();
        String hi=rankLevel(target.rankMax())>=rankLevel(source.rankMax())?target.rankMax():source.rankMax();
        if(lo.equals("BEGINNER"))lo="GUP_10";if(hi.equals("BEGINNER"))hi="GUP_10";
        BigDecimal wlo=target.weightMin()==null||source.weightMin()==null?null:target.weightMin().min(source.weightMin());
        BigDecimal whi=target.weightMax()==null||source.weightMax()==null?null:target.weightMax().max(source.weightMax());
        Parameters merged=new Parameters("",target.sex(),Math.min(target.ageMin(),source.ageMin()),Math.max(target.ageMax(),source.ageMax()),lo,hi,wlo,whi,target.boutRulesId());
        return new Parameters(generatedName(merged,sparring),merged.sex(),merged.ageMin(),merged.ageMax(),lo,hi,wlo,whi,merged.boutRulesId());
    }
    record RankBand(String min,String max){
        RankBand {if(min==null||max==null||rankLevel(min)>rankLevel(max))throw new IllegalArgumentException("Проверьте границы квалификации.");}
    }
    record WeightBand(BigDecimal min,BigDecimal max){
        WeightBand {if(min!=null&&max!=null&&min.compareTo(max)>=0)throw new IllegalArgumentException("Проверьте границы веса.");}
    }
    static List<WeightBand> weightsFromBounds(String raw,boolean openEnd){
        List<WeightBand> out=new ArrayList<>();BigDecimal lo=null;
        if(!raw.isBlank())for(String part:raw.strip().split(";",-1)){
            BigDecimal hi=weight(part);
            if(hi==null||lo!=null&&lo.compareTo(hi)>=0)throw new IllegalArgumentException("Границы веса должны идти строго по возрастанию.");
            out.add(new WeightBand(lo,hi));lo=hi;
        }
        if(openEnd&&lo!=null)out.add(new WeightBand(lo,null));
        if(out.isEmpty())throw new IllegalArgumentException("Введите границы веса или выберите произвольный диапазон.");
        return out;
    }
    static List<Parameters> crossRules(String name,String sex,int ageMin,int ageMax,List<RankBand> ranks,List<WeightBand> weights,UUID bout,boolean sparring){
        if(ageMin>ageMax)throw new IllegalArgumentException("Проверьте границы возраста.");
        if((long)ranks.size()*weights.size()>2000)throw new IllegalArgumentException("Не более 2000 правил.");
        List<Parameters> out=new ArrayList<>();
        for(RankBand rank:ranks)for(WeightBand w:weights){
            Parameters p=new Parameters("",sex,ageMin,ageMax,rank.min(),rank.max(),w.min(),w.max(),bout);
            String n=name.isBlank()?generatedName(p,sparring):name+(ranks.size()>1?" · "+ranksLabel(p):"")+(sparring&&weights.size()>1?" · "+shortWeight(p).toLowerCase(Locale.ROOT):"");
            out.add(new Parameters(n,sex,ageMin,ageMax,rank.min(),rank.max(),w.min(),w.max(),bout));
        }
        return out;
    }
    static String num(BigDecimal n){return n==null?"":n.stripTrailingZeros().toPlainString();}
    static String shortWeight(Parameters p){return p.weightMax()!=null?"До "+num(p.weightMax())+" кг":p.weightMin()!=null?"Свыше "+num(p.weightMin())+" кг":"Без ограничений";}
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
        TextField ageMin=text(Integer.toString(p.ageMin())),ageMax=text(Integer.toString(p.ageMax()));
        var sex=combo(List.of("MALE","FEMALE"),CategoryForms::sexName,p.sex());
        var lo=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,p.rankMin());
        var hi=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,p.rankMax());
        TextField wMin=text(num(p.weightMin())),wMax=text(num(p.weightMax()));wMin.setPromptText("Без нижней границы");wMax.setPromptText("Без верхней границы");
        var choices=new ArrayList<JsonNode>();choices.add(com.fasterxml.jackson.databind.node.NullNode.getInstance());
        bouts.stream().filter(b->t(b,"disciplineId").equals(t(discipline,"id"))).forEach(choices::add);
        var selected=choices.stream().filter(b->!b.isNull()&&Objects.equals(id(b),p.boutRulesId())).findFirst().orElse(choices.getFirst());
        var bout=combo(choices,b->b.isNull()?"Не задан":t(b,"name"),selected);
        f.add("Пол",sex);f.add("Возраст от (включ.)",ageMin);f.add("Возраст до (включ.)",ageMax);f.add("Квалификация от",lo);f.add("Квалификация до",hi);
        if(sparring){f.add("Вес свыше, кг",wMin);f.add("Вес до (включ.), кг",wMax);f.add("Регламент боя",bout);}
        TextArea why=new TextArea();why.setPromptText("При необходимости");why.setWrapText(true);why.setPrefRowCount(2);
        if(reason)f.add("Комментарий (необязательно)",why);
        return page.modal(title,f,()->{
            int min=intField(ageMin.getText(),"Возраст от",0,120),max=intField(ageMax.getText(),"Возраст до",0,120);
            if(min>max||rankLevel(lo.getValue())>rankLevel(hi.getValue()))throw new IllegalArgumentException("Проверьте границы возраста и квалификации.");
            BigDecimal a=sparring?weight(wMin.getText()):null,b=sparring?weight(wMax.getText()):null;
            if(a!=null&&b!=null&&a.compareTo(b)>=0)throw new IllegalArgumentException("Верхняя граница веса должна быть больше нижней.");
            return new Edited(titled(new Parameters("",sex.getValue(),min,max,lo.getValue(),hi.getValue(),a,b,sparring&&!bout.getValue().isNull()?id(bout.getValue()):null),t(discipline,"code")),reason?nullable(why.getText()):null);
        });
    }
}
