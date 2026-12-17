package ru.cus.client.registry;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xwpf.usermodel.*;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/** Reads tables only. No macros, external links or formula evaluation. */
public final class ApplicationFile {
    private ApplicationFile(){}
    public record Line(int number,List<String> cells){
        public String at(int index){return index>=0&&index<cells.size()?cells.get(index):"";}
    }
    public record Sheet(String name,List<Line> lines,int columns){public String toString(){return name;}}
    private static final int MAX_ROWS=5000,MAX_COLS=128;
    public static List<Sheet> read(Path file) throws IOException {
        if(Files.size(file)>20L*1024*1024)throw new IOException("Файл больше 20 МБ.");
        String name=file.getFileName().toString().toLowerCase(Locale.ROOT);
        if(name.endsWith(".xlsx")||name.endsWith(".xls")){
            try(Workbook book=WorkbookFactory.create(file.toFile(),null,true)){
                DataFormatter formatter=new DataFormatter(Locale.forLanguageTag("ru-RU"));
                formatter.setUseCachedValuesForFormulaCells(true);
                List<Sheet> sheets=new ArrayList<>();
                for(var s:book){
                    List<Line> rows=new ArrayList<>();
                    for(var row:s){
                        if(row.getLastCellNum()>MAX_COLS)throw new IOException("Слишком много столбцов (максимум 128).");
                        List<String> cells=new ArrayList<>();
                        for(int i=0;i<row.getLastCellNum();i++){
                            Cell cell=row.getCell(i);
                            String value="";
                            if(cell!=null){
                                CellType type=cell.getCellType()==CellType.FORMULA?cell.getCachedFormulaResultType():cell.getCellType();
                                if(type==CellType.NUMERIC&&DateUtil.isCellDateFormatted(cell))value=cell.getLocalDateTimeCellValue().toLocalDate().toString();
                                else value=formatter.formatCellValue(cell);
                            }
                            cells.add(value);
                        }
                        append(rows,row.getRowNum()+1,cells);
                    }
                    if(!rows.isEmpty())sheets.add(sheet(s.getSheetName(),rows));
                    if(sheets.size()>100)throw new IOException("Слишком много листов.");
                }
                return nonempty(sheets);
            }
        }
        if(name.endsWith(".docx")){
            try(InputStream in=Files.newInputStream(file);XWPFDocument doc=new XWPFDocument(in)){
                List<Sheet> sheets=new ArrayList<>();int n=0;
                for(var table:doc.getTables()){
                    List<Line> rows=new ArrayList<>();int i=0;
                    for(var row:table.getRows()){
                        List<String> cells=row.getTableCells().stream().map(XWPFTableCell::getText).toList();
                        append(rows,++i,cells);
                    }
                    if(!rows.isEmpty())sheets.add(sheet("Таблица "+(++n),rows));
                }
                return nonempty(sheets);
            }
        }
        if(name.endsWith(".csv")){
            byte[] bytes=Files.readAllBytes(file);String value;
            try{value=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();}
            catch(CharacterCodingException e){value=new String(bytes,Charset.forName("windows-1251"));}
            if(value.startsWith("\uFEFF"))value=value.substring(1);
            // Select delimiter from the first logical row (ignoring quoted text).
            int semi=0,comma=0,tab=0;boolean quoted=false;
            for(char c:value.toCharArray()){
                if(c=='"')quoted=!quoted;else if(!quoted){if(c=='\r'||c=='\n')break;if(c==';')semi++;if(c==',')comma++;if(c=='\t')tab++;}
            }
            char sep=tab>0&&tab>=semi&&tab>=comma?'\t':semi>0&&semi>=comma?';':',';
            List<Line> rows=new ArrayList<>();List<String> cells=new ArrayList<>();StringBuilder cell=new StringBuilder();quoted=false;int number=1;
            for(int i=0;i<value.length();i++){
                char c=value.charAt(i);
                if(c=='"'){
                    if(quoted&&i+1<value.length()&&value.charAt(i+1)=='"'){cell.append('"');i++;}
                    else if(quoted||cell.length()==0)quoted=!quoted;
                    else throw new IOException("Некорректные кавычки в CSV, запись "+number+".");
                }else if(!quoted&&c==sep){cells.add(cell.toString());cell.setLength(0);}
                else if(!quoted&&(c=='\r'||c=='\n')){
                    if(c=='\r'&&i+1<value.length()&&value.charAt(i+1)=='\n')i++;
                    cells.add(cell.toString());append(rows,number++,cells);cells=new ArrayList<>();cell.setLength(0);
                }else cell.append(c);
            }
            if(quoted)throw new IOException("Незакрытые кавычки в CSV.");
            cells.add(cell.toString());append(rows,number,cells);
            return nonempty(List.of(sheet("CSV",rows)));
        }
        throw new IOException("Выберите XLSX, XLS, DOCX или CSV.");
    }
    private static void append(List<Line> lines,int number,List<String> cells)throws IOException{
        if(cells.size()>MAX_COLS)throw new IOException("Максимум 128 столбцов.");
        if(cells.stream().allMatch(String::isBlank))return;
        if(lines.size()>=MAX_ROWS)throw new IOException("Максимум 5000 непустых строк в исходной таблице.");
        lines.add(new Line(number,List.copyOf(cells)));
    }
    private static Sheet sheet(String name,List<Line> lines){return new Sheet(name,List.copyOf(lines),lines.stream().mapToInt(l->l.cells().size()).max().orElse(0));}
    private static List<Sheet> nonempty(List<Sheet> sheets)throws IOException{
        if(sheets.stream().allMatch(s->s.lines().isEmpty()))throw new IOException("В файле нет непустых таблиц.");
        return List.copyOf(sheets);
    }
}
