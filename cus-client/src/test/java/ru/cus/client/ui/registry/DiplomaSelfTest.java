package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.awt.print.*;
import javax.print.*;
import java.io.*;
import static ru.cus.client.ui.registry.DiplomaPrint.*;

public class DiplomaSelfTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        var json=new ObjectMapper();
        String[] m={"МАЛЬЧИКОВ","МАЛЬЧИКОВ","ЮНОШЕЙ","ЮНОШЕЙ","ЮНИОРОВ"};
        String[] f={"ДЕВОЧЕК","ДЕВОЧЕК","ДЕВУШЕК","ДЕВУШЕК","ЮНИОРОК"};
        for(int i=0;i<5;i++){
            int a=6+i*2,b=a==14?17:a+1;
            check(DiplomaData.group("MALE",a,b).equals("СРЕДИ "+m[i]));
            check(DiplomaData.group("FEMALE",a,b).equals("СРЕДИ "+f[i]));
        }
        check(DiplomaData.group("FEMALE",9,10).isEmpty());
        for(int n:new int[]{2,3,4,5,6}){
            var v=json.createObjectNode();var r=json.createObjectNode();r.put("mainComplete",true);r.putArray("unresolvedTies");
            v.putObject("bracket").put("id",UUID.randomUUID().toString()).put("format",n==3||n==4?"ROUND":"OLYMPIC")
                    .put("thirdPlaceMatch",n==6).put("status","SUBMITTED");
            var p=v.putObject("categoryParameters").put("ageMin",10).put("ageMax",11).put("sex","FEMALE")
                    .put("rankMin","GUP_8").put("rankMax","GUP_7").put("weightMin",30).put("weightMax",35);
            var slots=v.putArray("slots");var places=r.putArray("places");
            for(int i=1;i<=n;i++){
                slots.addObject().put("entryId","k"+i).putObject("athlete").put("lastName","Тест").put("firstName","Имя").put("technicalRank","GUP_2");
                if(i<=4)places.addObject().put("entryId","k"+i).put("place",i==4&&n==5?3:i);
            }
            var d=DiplomaData.read(v,r,"TUL");
            check(d.prizes().size()==(n==5?4:Math.min(3,n)));
            check(d.division().equals("8–7 ГЫП"));
            check(DiplomaData.read(v,r,"SPARRING").division().endsWith("ДО 35 КГ"));
            p.remove("weightMax");
            check(DiplomaData.read(v,r,"SPARRING").division().endsWith("СВЫШЕ 30 КГ"));
            v.putArray("matches").addObject().put("acceptedAttemptId","replayed");
            check(!d.equals(DiplomaData.read(v,r,"TUL")));
            r.put("mainComplete",false);
            try{DiplomaData.read(v,r,"TUL");throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        var profile=new DiplomaPage.Profile("Serif",1,2,new double[12],new double[12],new double[12],Map.of(3,"Турнир"));
        var loaded=json.readValue(json.writeValueAsBytes(profile),DiplomaPage.Profile.class);
        check(loaded.common().get(3).equals("Турнир")&&loaded.y()==2);
        var page=new Page("Serif",List.of(new Line("НАГРАЖДАЕТСЯ",105,77,17,true,0,174),
                new Line("АЛЕКСАНДРОВСКИЙ-ПРЕОБРАЖЕНСКИЙ АЛЕКСАНДР",105,93,26,true,0,174)));
        check(page.preview().getWidth()==840);
        var format=new PageFormat();
        Paper paper=new Paper();paper.setSize(210*MM,297*MM);paper.setImageableArea(5*MM,5*MM,200*MM,287*MM);format.setPaper(paper);
        var g=page.preview().createGraphics();
        try{
            page.draw(g,format);
            var first=page.lines().getFirst();
            try{new Page("Serif",List.of(first,first)).draw(g,format);throw new AssertionError();}
            catch(IllegalArgumentException expected){check(expected.getMessage().contains("перекрываются"));}
            try{new Page("Serif",List.of(new Line("Тест",105,0,12,true,0,100))).draw(g,format);throw new AssertionError();}
            catch(IllegalArgumentException expected){check(expected.getMessage().contains("пределами"));}
        }finally{g.dispose();}
        var services=PrinterJob.lookupStreamPrintServices("application/postscript");
        if(services.length>0){
            var bytes=new ByteArrayOutputStream();
            var printer=services[0].getPrintService(bytes);
            String error=send(printer,List.of(page,page,page));
            if(!error.isEmpty())throw new AssertionError(error);
            String ps=bytes.toString(java.nio.charset.StandardCharsets.ISO_8859_1);
            check(ps.split("%%Page:").length==4);
            System.out.println("PostScript pages: 3");
        }
        System.out.println("DiplomaSelfTest passed");
    }
}
