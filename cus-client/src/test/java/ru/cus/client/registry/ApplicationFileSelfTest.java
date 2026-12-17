package ru.cus.client.registry;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import java.nio.file.*;
import java.util.*;
import static ru.cus.client.registry.RegistrationFields.*;

public final class ApplicationFileSelfTest {
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("cus-import");
        try{
            Path csv=dir.resolve("example.csv");Files.writeString(csv,"\uFEFFФИО;Дата рождения;Клуб\r\nПетров Иван;12.03.2013;\"Клуб; Север\"\r\n");
            var lines=ApplicationFile.read(csv).getFirst().lines();check(lines.size()==2&&lines.get(1).at(2).equals("Клуб; Север"),"CSV quoted semicolon");
            for(String ext:List.of("xlsx","xls")){
                Path path=dir.resolve("example."+ext);
                try(Workbook w=ext.equals("xlsx")?new XSSFWorkbook():new HSSFWorkbook()){
                    var sheet=w.createSheet("Заявка");sheet.createRow(2).createCell(0).setCellValue("Дата рождения");
                    var cell=sheet.createRow(3).createCell(0);cell.setCellValue(java.time.LocalDate.of(2013,3,12));
                    var style=w.createCellStyle();style.setDataFormat(w.createDataFormat().getFormat("dd.mm.yyyy"));cell.setCellStyle(style);
                    try(var out=Files.newOutputStream(path)){w.write(out);}
                }
                check(ApplicationFile.read(path).getFirst().lines().get(1).at(0).equals("2013-03-12"),"Excel date "+ext);
                check(ApplicationFile.read(path).getFirst().lines().getFirst().number()==3,"source row");
            }
            Path doc=dir.resolve("example.docx");
            try(XWPFDocument w=new XWPFDocument()){
                var table=w.createTable(2,2);table.getRow(0).getCell(0).setText("ФИО");table.getRow(1).getCell(0).setText("Петров Иван");
                try(var out=Files.newOutputStream(doc)){w.write(out);}
            }
            check(ApplicationFile.read(doc).getFirst().lines().get(1).at(0).equals("Петров Иван"),"Word");
            Map<Field,String> row=new EnumMap<>(Field.class);row.put(Field.FULL_NAME,"Петров Иван");row.put(Field.BIRTH,"12.03.2013");row.put(Field.SEX,"М");row.put(Field.RANK,"6 гып");row.put(Field.WEIGHT,"43,2");
            var parsed=convert(row,"Чингу","Иванов Иван",List.of("SPARRING","TUL"));
            check(parsed.technicalRank().equals("GUP_6")&&parsed.disciplines().size()==2&&parsed.declaredWeight().toPlainString().equals("43.2"),"normalized row");
            row.put(Field.DISCIPLINES,"Массоги");check(convert(row,"Чингу","",List.of("TUL")).disciplines().equals(List.of("SPARRING")),"explicit discipline");
            row.put(Field.DISCIPLINES,"");check(convert(row,"Чингу","",List.of("TUL")).disciplines().equals(List.of("SPARRING")),"weight adds sparring even with blank explicit discipline");
            row.put(Field.WEIGHT,"—");reject(()->convert(row,"Чингу","",List.of("TUL")));
            row.remove(Field.DISCIPLINES);row.put(Field.WEIGHT,"27кг");row.put(Field.TUL,"+");row.put(Field.RANK,"III");
            row.put(Field.FULL_NAME,"Тестов Иван Петрович Оглы");
            var auto=convert(row,"Чингу","Тестов Алексей Петрович Оглы",List.of());
            check(auto.technicalRank().equals("DAN_3")&&auto.middleName().equals("Петрович Оглы")&&auto.coach().middleName().equals("Петрович Оглы"),"roman and compound patronymic");
            check(auto.disciplines().containsAll(List.of("SPARRING","TUL")),"weight and tul");
            row.remove(Field.FULL_NAME);row.put(Field.LAST,"Тестов");row.put(Field.FIRST,"Иван Алексей");row.put(Field.MIDDLE,"Петрович Оглы");
            check(convert(row,"Клуб","",List.of()).firstName().equals("Иван Алексей"),"separate compound first name");
            check(guess("Ф.И.О.Спортсмена (полностью)")==Field.FULL_NAME&&guess("Датарождения (полностью)")==Field.BIRTH&&guess("Массоги (вес, кг)")==Field.WEIGHT&&guess("Формальный комплекс")==Field.TUL,"legacy header aliases");
            for(int i=1;i<=10;i++)check(rank(Integer.toString(i)).equals("GUP_"+i),"arabic rank "+i);
            check(rank("IV").equals("DAN_4")&&rank("Ⅱ").equals("DAN_2")&&rank("iii дан").equals("DAN_3")&&rank("3 дан").equals("DAN_3"),"roman and explicit ranks");
            reject(()->rank("11"));reject(()->rank("IIII"));
            reject(()->date("31.02.2013"));reject(()->weight("-1"));reject(()->sex(""));
            System.out.println("ApplicationFileSelfTest passed");
        }finally{try(var files=Files.walk(dir)){for(Path p:files.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    }
    private static void reject(Runnable r){try{r.run();throw new AssertionError("Expected validation error");}catch(IllegalArgumentException expected){}}
    private static void check(boolean value,String what){if(!value)throw new AssertionError(what);}
}
