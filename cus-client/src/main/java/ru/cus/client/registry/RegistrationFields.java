package ru.cus.client.registry;

import ru.cus.client.api.RegistryClient.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.*;
import java.util.*;

public final class RegistrationFields {
    private RegistrationFields(){}
    public enum Field {
        FULL_NAME("ФИО","фио","ф.и.о.","фамилия имя отчество","фамилия и имя"),
        LAST("Фамилия","фамилия"), FIRST("Имя","имя"), MIDDLE("Отчество","отчество"),
        BIRTH("Дата рождения","дата рождения","др","д.р."), SEX("Пол","пол"),
        RANK("Гып / дан","гып","гуп","дан","гып/дан","гып / дан","пояс","квалификация"),
        SPORT("Спортивный разряд","разряд","спортивный разряд"), WEIGHT("Вес, кг","вес","вес, кг","вес (кг)","масса"),
        CLUB("Клуб","клуб","команда","организация"), COACH("Тренер (ФИО)","тренер","фио тренера","тренер (фио)"),
        DISCIPLINES("Дисциплины","дисциплина","дисциплины","вид программы"),
        SPARRING("Массоги (да/нет)","спарринг","массоги","масоги","спарринг (да/нет)"), TUL("Туль (да/нет)","туль","тул","туль (да/нет)");
        public final String label;final List<String> aliases;
        Field(String label,String... aliases){this.label=label;this.aliases=List.of(aliases);}
        public String toString(){return label;}
    }
    public static String norm(String text){return text.strip().toLowerCase(Locale.ROOT).replace('ё','е').replaceAll("(?U)\\s+"," ");}
    public static Field guess(String header){
        String n=norm(header);
        Field exact=Arrays.stream(Field.values()).filter(f->f.aliases.contains(n)).findFirst().orElse(null);
        if(exact!=null)return exact;
        // Match common tabular headers deterministically, without guessing from personal data.
        String h=n.replaceAll("[^\\p{L}\\p{N}]","");
        if(h.startsWith("фиотренера")||h.startsWith("тренерфио"))return Field.COACH;
        if(h.startsWith("фиоспортсмена")||h.startsWith("фиоучастника")||h.equals("фиополностью"))return Field.FULL_NAME;
        if(h.startsWith("датарождения"))return Field.BIRTH;
        if(h.startsWith("техкаяквалификация")||h.startsWith("техническаяквалификация")||h.equals("техквалификация"))return Field.RANK;
        if(h.startsWith("спортквалификация")||h.startsWith("спортивнаяквалификация"))return Field.SPORT;
        if(h.startsWith("формальныйкомплекс"))return Field.TUL;
        if((h.startsWith("массоги")||h.startsWith("спарринг"))&&h.contains("вес"))return Field.WEIGHT;
        return null;
    }
    public static String nullable(String s){return s==null||s.isBlank()?null:s.strip();}
    public static String required(String s,String label){if(nullable(s)==null)throw new IllegalArgumentException("Укажите "+label+".");return s.strip();}
    public static String date(String s){
        s=required(s,"дату рождения");
        for(var f:List.of(DateTimeFormatter.ISO_LOCAL_DATE,DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT),DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT))){
            try{return LocalDate.parse(s,f).toString();}catch(DateTimeException ignored){}
        }throw new IllegalArgumentException("Дата рождения: ДД.ММ.ГГГГ.");
    }
    public static BigDecimal weight(String s){
        if(nullable(s)==null||List.of("-","—","–","нет").contains(norm(s)))return null;
        try{
            BigDecimal n=new BigDecimal(norm(s).replaceFirst("\\s*кг$","").replace(',','.')).stripTrailingZeros();
            if(n.signum()<=0||n.compareTo(new BigDecimal("999.999"))>0||n.scale()>3)throw new NumberFormatException();
            return n;
        }catch(NumberFormatException e){throw new IllegalArgumentException("Вес: положительное число, до 3 знаков после запятой.");}
    }
    public static String sex(String s){return switch(norm(s)){
        case "м","муж","муж.","мужской","male","m"->"MALE";
        case "ж","жен","жен.","женский","female","f"->"FEMALE";
        default->throw new IllegalArgumentException("Пол: М или Ж.");};}
    public static List<String> ranks(){List<String> r=new ArrayList<>();r.add("BEGINNER");for(int i=10;i>=1;i--)r.add("GUP_"+i);for(int i=1;i<=9;i++)r.add("DAN_"+i);return List.copyOf(r);}
    public static String rankLabel(String code){if(code==null||code.isBlank())return "";if(code.equals("BEGINNER"))return "Новичок";return code.substring(4)+(code.startsWith("GUP")?" гып":" дан");}
    public static String rank(String s){
        String n=norm(java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFKC));if(n.equals("новичок")||n.equals("начинающий")||n.equals("б/п"))return "BEGINNER";
        String code=n.toUpperCase(Locale.ROOT);if(ranks().contains(code))return code;
        if(n.matches("[0-9]{1,2}")){
            code="GUP_"+Integer.parseInt(n);if(ranks().contains(code))return code;
        }
        String roman=n.replaceFirst("\\s*[- ]?\\s*(дан|dan)$","").toUpperCase(Locale.ROOT);
        int dan=List.of("I","II","III","IV","V","VI","VII","VIII","IX").indexOf(roman)+1;
        if(dan>0)return "DAN_"+dan;
        var m=java.util.regex.Pattern.compile("(\\d{1,2})\\s*[- ]?\\s*(гып|гуп|gup|kup|дан|dan)").matcher(n);
        if(m.matches()){code=(List.of("дан","dan").contains(m.group(2))?"DAN_":"GUP_")+Integer.parseInt(m.group(1));if(ranks().contains(code))return code;}
        throw new IllegalArgumentException("Квалификация: 1–10 (гып), I–IX (дан), 6 гып, 1 дан или новичок.");
    }
    public static CoachInput person(String s){String[] names=required(s,"ФИО").split("(?U)\\s+",3);
        if(names.length<2)throw new IllegalArgumentException("ФИО: фамилия, имя, необязательное отчество.");
        return new CoachInput(names[0],names[1],names.length==3?names[2]:null);}
    private static boolean yes(String s){return switch(norm(s)){case "","-","—","–","нет","0","false"->false;case "+","да","1","x","х","true","✓"->true;default->throw new IllegalArgumentException("Признак дисциплины: да/нет, +/-, 1/0.");};}
    public static ImportRow convert(Map<Field,String> values,String defaultClub,String defaultCoach,List<String> defaultDisc){
        java.util.function.Function<Field,String> v=f->values.getOrDefault(f,"");
        CoachInput name=nullable(v.apply(Field.FULL_NAME))==null?new CoachInput(required(v.apply(Field.LAST),"фамилию"),required(v.apply(Field.FIRST),"имя"),nullable(v.apply(Field.MIDDLE))):person(v.apply(Field.FULL_NAME));
        String club=nullable(v.apply(Field.CLUB));if(club==null)club=defaultClub;
        String coach=nullable(v.apply(Field.COACH));if(coach==null)coach=defaultCoach;
        Set<String> disciplines=new LinkedHashSet<>();
        if(!v.apply(Field.DISCIPLINES).isBlank())for(String item:v.apply(Field.DISCIPLINES).split("[,;/+]+")){
            disciplines.add(switch(norm(item)){case "спарринг","спаринг","массоги","масоги","sparring"->"SPARRING";case "туль","тул","тулъ","tul","patterns"->"TUL";default->throw new IllegalArgumentException("Неизвестная дисциплина: "+item);});
        }
        if(yes(v.apply(Field.SPARRING)))disciplines.add("SPARRING");if(yes(v.apply(Field.TUL)))disciplines.add("TUL");
        if(disciplines.isEmpty()&&!values.containsKey(Field.DISCIPLINES)&&!values.containsKey(Field.SPARRING)&&!values.containsKey(Field.TUL))disciplines.addAll(defaultDisc);
        BigDecimal weight=weight(v.apply(Field.WEIGHT));
        if(weight!=null)disciplines.add("SPARRING");
        if(disciplines.isEmpty())throw new IllegalArgumentException("Укажите дисциплину.");
        if(disciplines.contains("SPARRING")&&weight==null)throw new IllegalArgumentException("Укажите вес для спарринга.");
        return new ImportRow(name.lastName(),name.firstName(),name.middleName(),date(v.apply(Field.BIRTH)),sex(v.apply(Field.SEX)),rank(v.apply(Field.RANK)),
            nullable(v.apply(Field.SPORT)),weight,"UNKNOWN",required(club,"клуб"),null,nullable(coach)==null?null:person(coach),null,List.copyOf(disciplines));
    }
}
