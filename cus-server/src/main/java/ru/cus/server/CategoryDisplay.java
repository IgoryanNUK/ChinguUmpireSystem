package ru.cus.server;

import java.math.BigDecimal;

/** A display title is derived from the immutable category parameters, not a free-text label. */
final class CategoryDisplay {
    private CategoryDisplay(){}
    static String title(String code,String sex,int min,int max,String rankMin,String rankMax,BigDecimal weightMin,BigDecimal weightMax){
        String discipline="SPARRING".equals(code)?"Массоги":"TUL".equals(code)?"Туль":code;
        String s=("MALE".equals(sex)?"М":"Ж")+", "+min+(min==max?"":"–"+max)+" лет · "+ranks(rankMin,rankMax);
        if("SPARRING".equals(code))s+=" · "+(weightMin==null?(weightMax==null?"без ограничений веса":"до "+num(weightMax)+" кг"):(weightMax==null?"свыше "+num(weightMin)+" кг":"свыше "+num(weightMin)+" до "+num(weightMax)+" кг"));
        return discipline+" · "+s;
    }
    private static String num(BigDecimal v){return v.stripTrailingZeros().toPlainString();}
    private static String rank(String r){return r.equals("BEGINNER")?"10 гып":r.substring(4)+(r.startsWith("GUP_")?" гып":" дан");}
    private static String ranks(String a,String b){
        if(a.equals("BEGINNER"))a="GUP_10";if(b.equals("BEGINNER"))b="GUP_10";
        if(a.equals(b))return rank(a);
        return (a.startsWith("GUP_")&&b.startsWith("GUP_")||a.startsWith("DAN_")&&b.startsWith("DAN_"))?a.substring(4)+"–"+rank(b):rank(a)+" — "+rank(b);
    }
}
