package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import ru.cus.client.api.RegistryClient;
import ru.cus.client.api.RegistryClient.*;
import ru.cus.client.registry.ApplicationFile;
import ru.cus.client.registry.ApplicationFile.*;
import ru.cus.client.registry.RegistrationFields.Field;
import ru.cus.client.ui.tournaments.StyledDialogs;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.registry.RegistrationFields.*;

/** An in-workspace wizard; the same immutable batch is sent for preview and commit. */
final class ImportPage extends VBox {
    private final RegistryPage owner;
    private final RegistryClient api;
    private final Data data;
    private final BooleanSupplier dark;
    private final Runnable exit;
    private final Label filename=label("","muted"),hint=wrap("","tournament-message");
    private final Button back,choose,next;
    private final VBox content=new VBox(12);
    private final ComboBox<Sheet> sheets=combo(List.of(),Sheet::name,null);
    private final ComboBox<Line> header=combo(List.of(),l->"Строка "+l.number()+": "+String.join(" / ",l.cells().stream().filter(s->!s.isBlank()).limit(3).toList()),null);
    private final TextField lastRow=text(""),club=text(""),coach=text("");
    private final Map<Field,ComboBox<Integer>> mapping=new EnumMap<>(Field.class);
    private final Map<String,CheckBox> defaults=new LinkedHashMap<>();
    private final TableView<Line> raw=table();
    private final TitledPane rawPreview=new TitledPane("Исходная таблица",raw);
    private final TableView<DraftRow> review=table();
    private final List<DraftRow> rows=new ArrayList<>();
    private final Button edit,exclude,check,commit;
    private Batch validated;
    private boolean reviewing,loaded,disposed;
    private static final class DraftRow {
        final int source;
        final EnumMap<Field,String> values;
        UUID clubId,coachId;
        String error="";
        ImportRow parsed;
        DraftRow(int source,EnumMap<Field,String> values){this.source=source;this.values=values;}
    }
    ImportPage(RegistryPage owner,RegistryClient api,Data data,BooleanSupplier dark,Runnable exit){
        super(12);this.owner=owner;this.api=api;this.data=data;this.dark=dark;this.exit=exit;
        back=button("Назад",false,this::back);choose=button("Выбрать файл",false,this::chooseFile);next=button("К проверке",true,this::prepare);
        edit=button("Исправить строку",false,this::edit);exclude=button("Исключить",false,this::exclude);
        check=button("Проверить",false,this::check);commit=button("Сохранить заявку",true,this::commit);
        getChildren().addAll(row(back,label("Импорт заявки","section-title"),space(),choose),filename,content,hint);VBox.setVgrow(content,Priority.ALWAYS);
        filename.setWrapText(true);hint.setWrapText(true);
        sheets.valueProperty().addListener((o,a,b)->selectSheet());
        header.valueProperty().addListener((o,a,b)->mapColumns());
        for(JsonNode d:data.disciplines())if(d.path("enabled").asBoolean()&&t(d,"participantType").equals("INDIVIDUAL")&&List.of("SPARRING","TUL").contains(t(d,"code")))
            defaults.put(t(d,"code"),new CheckBox(t(d,"name")));
        review.getColumns().setAll(col("Строка",80,r->Integer.toString(r.source)),
                col("Фамилия",145,r->namePart(r,Field.LAST)),col("Имя",130,r->namePart(r,Field.FIRST)),col("Отчество",155,r->namePart(r,Field.MIDDLE)),
                col("Проверка",300,r->r.error.isBlank()?"Готово":r.error),
                col("Гып / дан",105,r->r.parsed==null?value(r,Field.RANK):rankLabel(r.parsed.technicalRank())),col("Вес",80,r->value(r,Field.WEIGHT)),
                col("Туль",80,r->r.parsed==null?"—":r.parsed.disciplines().contains("TUL")?"Да":"—"),
                col("Массоги",105,r->r.parsed==null?"—":r.parsed.disciplines().contains("SPARRING")?"Да":"—"),
                col("Дата рождения",115,r->value(r,Field.BIRTH)),col("Клуб",150,r->value(r,Field.CLUB).isBlank()?club.getText():value(r,Field.CLUB)),
                col("Тренер",175,r->value(r,Field.COACH).isBlank()?coach.getText():value(r,Field.COACH)));
        review.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        review.setOnMouseClicked(e->{if(e.getClickCount()==2)edit();});
        review.getSelectionModel().selectedItemProperty().addListener((o,a,b)->state());
        showMapping();
    }
    boolean hasDraft(){return loaded;}
    void dispose(){disposed=true;}
    void chooseFile(){
        if(loaded&&!StyledDialogs.confirm(this,dark.getAsBoolean(),"Заменить заявку?","Текущие несохранённые данные будут сброшены.","Заменить"))return;
        FileChooser picker=new FileChooser();picker.setTitle("Открыть заявку");
        picker.getExtensionFilters().add(new FileChooser.ExtensionFilter("Заявки (Excel, Word, CSV)","*.xlsx","*.xls","*.docx","*.csv"));
        var file=picker.showOpenDialog(getScene()==null?null:getScene().getWindow());
        if(file==null)return;
        owner.run(()->CompletableFuture.supplyAsync(()->{try{return ApplicationFile.read(file.toPath());}catch(IOException e){throw new CompletionException(e);}}),list->{
            if(disposed)return;loaded=true;reviewing=false;validated=null;rows.clear();filename.setText(file.getName());
            sheets.getItems().setAll(list);sheets.setValue(list.getFirst());selectSheet();showMapping();
        },false);
    }
    private void selectSheet(){
        Sheet s=sheets.getValue();if(s==null)return;
        header.getItems().setAll(s.lines());header.setValue(s.lines().getFirst());lastRow.setText(Integer.toString(s.lines().getLast().number()));mapColumns();
    }
    private void mapColumns(){
        if(sheets.getValue()==null||header.getValue()==null)return;
        Sheet sheet=sheets.getValue();Line h=header.getValue();
        List<Integer> indexes=new ArrayList<>();indexes.add(-1);for(int i=0;i<sheet.columns();i++)indexes.add(i);
        mapping.clear();
        for(Field f:Field.values()){
            int proposed=-1;for(int i=0;i<sheet.columns();i++)if(guess(h.at(i))==f){if(proposed>=0){proposed=-1;break;}proposed=i;}
            var c=combo(indexes,i->i<0?"—":(i+1)+" · "+(h.at(i).isBlank()?"Без заголовка":h.at(i)),proposed);c.setPrefWidth(200);c.setMinWidth(140);mapping.put(f,c);
        }
        raw.getColumns().clear();raw.getColumns().add(col("Строка",95,l->Integer.toString(l.number())));
        for(int i=0;i<sheet.columns();i++){final int index=i;raw.getColumns().add(col((i+1)+" · "+h.at(i),Math.min(340,Math.max(145,20+h.at(i).length()*8)),l->l.at(index)));}
        raw.getItems().setAll(sheet.lines().stream().filter(l->l.number()>h.number()).limit(12).toList());
        if(!reviewing)showMapping();
    }
    private void showMapping(){
        reviewing=false;content.getChildren().clear();
        if(!loaded){content.getChildren().add(wrap("Выберите XLSX, XLS, DOCX или CSV.","muted"));next.setDisable(true);hint.setText("");return;}
        sheets.setMinWidth(150);sheets.setMaxWidth(Double.MAX_VALUE);header.setMaxWidth(Double.MAX_VALUE);
        lastRow.setPrefWidth(85);lastRow.setMinWidth(85);lastRow.setMaxWidth(85);
        raw.setPrefHeight(62+35*Math.max(1,raw.getItems().size()));raw.setMinHeight(Region.USE_PREF_SIZE);
        rawPreview.setMinHeight(Region.USE_PREF_SIZE);rawPreview.setExpanded(false);rawPreview.setAnimated(false);

        GridPane selectors=new GridPane();selectors.setHgap(12);selectors.setVgap(8);
        Label sheetLabel=label("Лист / таблица","muted"),endLabel=label("До строки","muted"),headerLabel=label("Заголовок","muted");
        for(Label l:List.of(sheetLabel,endLabel,headerLabel))l.setMinWidth(Region.USE_PREF_SIZE);
        sheetLabel.setLabelFor(sheets);endLabel.setLabelFor(lastRow);headerLabel.setLabelFor(header);
        selectors.addRow(0,sheetLabel,sheets,endLabel,lastRow);selectors.add(headerLabel,0,1);selectors.add(header,1,1,3,1);
        GridPane.setHgrow(sheets,Priority.ALWAYS);GridPane.setHgrow(header,Priority.ALWAYS);

        GridPane grid=new GridPane();grid.setVgap(9);grid.setHgap(16);
        for(int i=0;i<4;i++){ColumnConstraints c=new ColumnConstraints();if(i%2==0)c.setMinWidth(Region.USE_PREF_SIZE);else {c.setHgrow(Priority.ALWAYS);c.setMinWidth(140);c.setFillWidth(true);}grid.getColumnConstraints().add(c);}
        int i=0;for(Field f:Field.values()){int side=i%2;int r=i/2;Label l=label(f.label,"muted");l.setMinWidth(Region.USE_PREF_SIZE);l.setLabelFor(mapping.get(f));grid.add(l,side*2,r);grid.add(mapping.get(f),side*2+1,r);GridPane.setHgrow(mapping.get(f),Priority.ALWAYS);i++;}
        grid.setMinHeight(Region.USE_PREF_SIZE);
        club.setPromptText("Клуб для всей заявки");coach.setPromptText("Тренер для всей заявки (ФИО)");HBox.setHgrow(club,Priority.ALWAYS);HBox.setHgrow(coach,Priority.ALWAYS);
        HBox disc=row(label("Дисциплины по умолчанию","muted"));disc.getChildren().addAll(defaults.values());
        VBox fields=new VBox(12,selectors,rawPreview,label("Сопоставление столбцов","section-title"),grid,new Separator(),row(club,coach),disc,
                wrap("Указан вес — участник заявлен в массоги. Проверить и исправить ФИО можно на следующем шаге.","muted"),row(space(),next));
        fields.setMinHeight(Region.USE_PREF_SIZE);fields.setPadding(new Insets(4,12,8,0));
        ScrollPane scroll=new ScrollPane(fields);scroll.setFitToWidth(true);scroll.setFitToHeight(false);scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);VBox.setVgrow(scroll,Priority.ALWAYS);
        scroll.getStyleClass().add("registry-mapping");
        content.getChildren().setAll(scroll);
        next.setDisable(false);hint.setText("Проверьте сопоставление и последнюю строку. Пустые строки пропускаются.");
    }
    private void prepare(){
        if(!loaded)return;
        try{
            Set<Integer> used=new HashSet<>();Map<Field,Integer> mapped=new EnumMap<>(Field.class);
            mapping.forEach((f,c)->{int num=c.getValue();if(num>=0){if(!used.add(num))throw new IllegalArgumentException("Один столбец назначен нескольким полям.");mapped.put(f,num);}});
            if(mapped.containsKey(Field.FULL_NAME)&&(mapped.containsKey(Field.LAST)||mapped.containsKey(Field.FIRST)||mapped.containsKey(Field.MIDDLE)))throw new IllegalArgumentException("Сопоставьте либо ФИО, либо отдельные части имени.");
            if(!mapped.containsKey(Field.FULL_NAME)&&!(mapped.containsKey(Field.LAST)&&mapped.containsKey(Field.FIRST)))throw new IllegalArgumentException("Сопоставьте ФИО либо фамилию и имя.");
            int end=Integer.parseInt(lastRow.getText().strip());int start=header.getValue().number();if(end<=start)throw new IllegalArgumentException("Последняя строка должна быть после заголовка.");
            List<Line> selected=sheets.getValue().lines().stream().filter(l->l.number()>start&&l.number()<=end).toList();
            if(selected.isEmpty()||selected.size()>1000)throw new IllegalArgumentException("Выберите от 1 до 1000 строк заявки.");
            rows.clear();for(Line line:selected){EnumMap<Field,String> vals=new EnumMap<>(Field.class);mapped.forEach((f,c)->{vals.put(f,line.at(c));});rows.add(new DraftRow(line.number(),vals));}
            reviewing=true;validated=null;showReview();check();
        }catch(NumberFormatException e){hint.setText("Укажите номер последней строки.");}catch(IllegalArgumentException e){hint.setText(e.getMessage());}
    }
    private void showReview(){
        reviewing=true;content.getChildren().setAll(row(edit,exclude,space(),check,commit),review);review.getItems().setAll(rows);state();
    }
    private static String value(DraftRow r,Field f){return r.values.getOrDefault(f,"");}
    private static String namePart(DraftRow r,Field field){
        if(!r.values.containsKey(Field.FULL_NAME))return value(r,field);
        try{
            CoachInput p=person(value(r,Field.FULL_NAME));
            return switch(field){case LAST->p.lastName();case FIRST->p.firstName();case MIDDLE->p.middleName()==null?"":p.middleName();default->"";};
        }catch(IllegalArgumentException ex){return field==Field.LAST?value(r,Field.FULL_NAME):"";}
    }
    private List<String> defaultDisc(){return defaults.entrySet().stream().filter(e->e.getValue().isSelected()).map(Map.Entry::getKey).toList();}
    void invalidate(){validated=null;state();hint.setText("Требуется повторная проверка.");}
    void check(){
        if(!reviewing)return;
        validated=null;List<ImportRow> parsed=new ArrayList<>();int errors=0;
        for(DraftRow r:rows){
            r.error="";r.parsed=null;
            try{
                ImportRow p=convert(r.values,club.getText(),coach.getText(),defaultDisc());
                if(p.disciplines().contains("SPARRING")&&!defaults.containsKey("SPARRING"))
                    throw new IllegalArgumentException("Массоги отключены в настройках соревнований. Включите дисциплину или уберите вес.");
                if(r.clubId!=null||r.coachId!=null)p=new ImportRow(p.lastName(),p.firstName(),p.middleName(),p.birthDate(),p.sex(),p.technicalRank(),p.sportRank(),p.declaredWeight(),p.medicalStatus(),
                    r.clubId==null?p.club():null,r.clubId,r.coachId==null?p.coach():null,r.coachId,p.disciplines());
                r.parsed=p;parsed.add(p);r.error="Ожидает проверки";
            }catch(IllegalArgumentException e){r.error=e.getMessage();errors++;}
        }
        review.refresh();state();
        if(rows.isEmpty()||errors>0){hint.setText("Строк: "+rows.size()+" · Требуют исправления: "+errors+". Исправьте или исключите их.");return;}
        Batch batch=new Batch(parsed);
        owner.run(()->api.preview(batch),preview->apply(preview,batch),false);
    }
    private void apply(JsonNode preview,Batch batch){
        JsonNode checks=preview.path("rows");
        if(!checks.isArray()||checks.size()!=rows.size()){invalidate();hint.setText("Некорректный ответ проверки.");return;}
        int invalid=0;Set<Integer> seen=new HashSet<>();
        for(JsonNode c:checks){int i=c.path("row").asInt()-1;if(i<0||i>=rows.size()||!seen.add(i)||!c.path("issues").isArray()){invalidate();hint.setText("Некорректный ответ проверки.");return;}
            List<String> issues=new ArrayList<>();c.path("issues").forEach(issue->issues.add(issue(issue)));rows.get(i).error=String.join("; ",issues);if(!issues.isEmpty())invalid++;
        }
        if(!preview.path("invalid").isInt()||preview.path("invalid").asInt()!=invalid){invalidate();hint.setText("Некорректный ответ проверки.");return;}
        validated=invalid==0?batch:null;review.refresh();state();hint.setText("Строк: "+rows.size()+" · Готово: "+(rows.size()-invalid)+" · Ошибок: "+invalid);
    }
    private static String issue(JsonNode n){return switch(t(n,"code")){
        case "EXISTING_ATHLETE"->"Участник уже есть в реестре";case "DUPLICATE_IN_BATCH"->"Дубль в заявке";
        case "AMBIGUOUS_CLUB"->"Несколько одноимённых клубов — выберите клуб";case "AMBIGUOUS_COACH"->"Несколько одноимённых тренеров — выберите тренера";
        case "INVALID_DISCIPLINE"->"Дисциплина отключена или неизвестна";case "WEIGHT_REQUIRED"->"Не указан вес для спарринга";
        case "INVALID_ATHLETE"->switch(t(n,"message")){case "birthDate cannot be after ageReferenceDate"->"Дата рождения позже даты определения возраста";case "Weight must be 0.001..999.999 kg with at most 3 decimal places"->"Некорректный вес";case "Text must be at most 256 characters and contain no NUL"->"Слишком длинное или недопустимое значение";default->t(n,"message");};
        case "CLUB_REQUIRED"->"Не указан клуб";case "INVALID_COACH"->"Некорректное ФИО тренера";
        default->t(n,"message");};}
    private void edit(){
        DraftRow r=review.getSelectionModel().getSelectedItem();if(r==null||!reviewing)return;
        Form f=new Form();Map<Field,TextField> controls=new EnumMap<>(Field.class);
        // Review allows fixing unmapped fields too.
        List<Field> fields=new ArrayList<>(List.of(Field.BIRTH,Field.SEX,Field.RANK,Field.SPORT,Field.WEIGHT,Field.CLUB,Field.COACH,Field.DISCIPLINES,Field.SPARRING,Field.TUL));
        fields.addAll(0,List.of(Field.LAST,Field.FIRST,Field.MIDDLE));
        Map<Field,String> split=new EnumMap<>(Field.class);
        if(r.values.containsKey(Field.FULL_NAME)){
            try{CoachInput person=person(value(r,Field.FULL_NAME));split.put(Field.LAST,person.lastName());split.put(Field.FIRST,person.firstName());split.put(Field.MIDDLE,person.middleName());}
            catch(IllegalArgumentException ex){split.put(Field.LAST,value(r,Field.FULL_NAME));}
        }
        for(Field field:fields){TextField input=text(split.getOrDefault(field,value(r,field)));if(field==Field.CLUB)input.setPromptText(club.getText());if(field==Field.COACH)input.setPromptText(coach.getText());if(field==Field.DISCIPLINES)input.setPromptText("Туль, спарринг");controls.put(field,input);f.add(field.label,input);}
        var clubs=new ArrayList<JsonNode>();clubs.add(com.fasterxml.jackson.databind.node.NullNode.getInstance());clubs.addAll(data.clubs());
        var coaches=new ArrayList<JsonNode>();coaches.add(com.fasterxml.jackson.databind.node.NullNode.getInstance());coaches.addAll(data.coaches());
        var clubChoice=combo(clubs,n->n.isNull()?"По названию":t(n,"name")+" "+t(n,"region")+" · "+t(n,"id").substring(0,8),r.clubId==null?clubs.getFirst():data.lookup(Resource.CLUBS,r.clubId.toString()));
        var coachChoice=combo(coaches,n->n.isNull()?"По ФИО":fio(n)+" · "+t(n,"id").substring(0,8),r.coachId==null?coaches.getFirst():data.lookup(Resource.COACHES,r.coachId.toString()));
        f.add("Существующий клуб",clubChoice);f.add("Существующий тренер",coachChoice);
        Boolean saved=dialog(this,dark.getAsBoolean(),"Строка "+r.source,f,()->{
            r.values.remove(Field.FULL_NAME);
            controls.forEach((field,input)->{if(r.values.containsKey(field)||!input.getText().isBlank())r.values.put(field,input.getText());});
            r.clubId=clubChoice.getValue()==null||clubChoice.getValue().isNull()?null:id(clubChoice.getValue());
            r.coachId=coachChoice.getValue()==null||coachChoice.getValue().isNull()?null:id(coachChoice.getValue());
            if(r.clubId!=null)r.values.put(Field.CLUB,t(clubChoice.getValue(),"name"));
            if(r.coachId!=null)r.values.put(Field.COACH,fio(coachChoice.getValue()));
            return true;
        });if(Boolean.TRUE.equals(saved)){invalidate();check();}
    }
    private void exclude(){
        List<DraftRow> selected=List.copyOf(review.getSelectionModel().getSelectedItems());if(selected.isEmpty())return;
        if(!StyledDialogs.confirm(this,dark.getAsBoolean(),"Исключить строки?","Строки ("+selected.size()+") не будут импортированы.","Исключить"))return;
        rows.removeAll(selected);review.getItems().setAll(rows);invalidate();check();
    }
    private void commit(){
        Batch batch=validated;if(batch==null)return;
        if(!StyledDialogs.confirm(this,dark.getAsBoolean(),"Сохранить заявку?","Участников: "+batch.athletes().size()+". Недостающие клубы и тренеры будут созданы.","Сохранить"))return;
        owner.run(()->api.commit(batch),result->{
            if(result.path("committed").asBoolean(false)){owner.imported(batch.athletes().size());loaded=false;exit.run();}
            else apply(result.path("preview"),batch);
        },true);
    }
    private void back(){
        if(reviewing){if(!StyledDialogs.confirm(this,dark.getAsBoolean(),"Вернуться к сопоставлению?","Исправления строк и исключения будут сброшены.","Вернуться"))return;rows.clear();invalidate();showMapping();}
        else if(!loaded||StyledDialogs.confirm(this,dark.getAsBoolean(),"Закрыть импорт?","Несохранённая заявка будет сброшена.","Закрыть"))exit.run();
    }
    private void state(){edit.setDisable(review.getSelectionModel().getSelectedItem()==null);exclude.setDisable(review.getSelectionModel().getSelectedItem()==null);check.setDisable(rows.isEmpty());commit.setDisable(validated==null);}
}
