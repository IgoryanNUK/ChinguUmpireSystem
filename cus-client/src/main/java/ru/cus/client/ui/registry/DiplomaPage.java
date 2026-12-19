package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.*;
import javafx.animation.PauseTransition;
import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import ru.cus.client.api.CategoryClient;
import javax.print.PrintService;
import java.awt.print.PrinterJob;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.prefs.Preferences;
import static ru.cus.client.ui.registry.DiplomaPrint.*;
import static ru.cus.client.ui.registry.DiplomaData.*;

public final class DiplomaPage extends CategoryPage {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final String[] LABELS={"Заголовок","Фамилия и имя","Место","Соревнования","Дата","Группа","Возраст","Заголовок программы","Программа","Квалификация и вес","Подпись","Судья"};
    private static final double[] Y={77,93,109,122,151,166,175,189,198,208,245,245};
    private static final double[] SIZE={17,26,21,13,14,16,16,13,17,16,13,13};
    private static final int[] COMMON={0,3,4,7,10,11};
    record Profile(String font,double x,double y,double[] offsets,double[] positions,double[] sizes,Map<Integer,String> common){}
    record Item(JsonNode header){
        public String toString(){return BracketCanvas.title(header);}
        UUID id(){return UUID.fromString(header.path("id").asText());}
    }
    private final TextInputControl[] fields=new TextInputControl[LABELS.length];
    private final TextField search=new TextField(),profileName=new TextField();
    private final ComboBox<String> profiles=new ComboBox<>(),fonts=new ComboBox<>(),block=new ComboBox<>(),printers=new ComboBox<>();
    private final ComboBox<Item> source=new ComboBox<>();
    private final ComboBox<Prize> person=new ComboBox<>();
    private final Map<String,PrintService> devices=new LinkedHashMap<>();
    private final Map<String,String> codes=new HashMap<>();
    private final Map<String,String[]> edits=new HashMap<>();
    private final List<Item> all=new ArrayList<>();
    private final ImageView preview=new ImageView();
    private final Label status=new Label(),count=new Label();
    private final PauseTransition refresh=new PauseTransition(Duration.millis(120));
    private final Spinner<Double> dx=number(-70,70,0),dy=number(-70,70,0),offset=number(-150,150,0),position=number(0,297,77),size=number(8,50,17);
    private final Path folder;
    private final Preferences marks;
    private final Button one=button("Печать одной",()->print(false,false)),batch=button("Весь комплект",()->print(true,false)),
            test=button("Пробная печать",()->print(false,true));
    private DiplomaData data;
    private double[] xs=new double[Y.length],ys=Y.clone(),sizes=SIZE.clone();
    private boolean loading,invalid;
    private String printerName;
    private static Spinner<Double> number(double min,double max,double value){
        var s=new Spinner<Double>(min,max,value,.5);s.setPrefWidth(115);s.setEditable(true);
        s.focusedProperty().addListener((o,a,b)->{if(!b)try{s.commitValue();}catch(RuntimeException ex){s.cancelEdit();}});
        return s;
    }
    private static Button button(String text,Runnable action){
        Button b=new Button(text);b.setOnAction(e->action.run());return b;
    }
    private static HBox row(Node... nodes){
        var r=new HBox(8,nodes);r.setAlignment(Pos.CENTER_LEFT);return r;
    }
    private static VBox field(String label,Node input){
        var l=new Label(label);l.getStyleClass().add("muted");
        var v=new VBox(3,l,input);HBox.setHgrow(v,Priority.ALWAYS);return v;
    }
    private static Tab panel(String label,VBox content){
        var scroll=new ScrollPane(content);scroll.setFitToWidth(true);scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        content.setPadding(new Insets(12));var t=new Tab(label,scroll);t.setClosable(false);return t;
    }
    public DiplomaPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,UUID event,String title,LocalDate date){
        super(api,dark,busy,expired);
        folder=Path.of(System.getProperty("user.home"),"Chingu Umpire System","Diplomas",event.toString());
        marks=DiplomaMarks.store(event);
        printerName=marks.get("printer","");
        setSpacing(10);setPadding(new Insets(24));
        for(int i=0;i<fields.length;i++){
            fields[i]=i==3?new TextArea():new TextField();
            fields[i].setPromptText(LABELS[i]);
            fields[i].textProperty().addListener((o,a,b)->{if(!loading){saveCurrent();refresh.playFromStart();}});
        }
        ((TextArea)fields[3]).setPrefRowCount(4);((TextArea)fields[3]).setPrefColumnCount(18);
        fields[0].setText("НАГРАЖДАЕТСЯ");
        fields[3].setText(title.contains("352")?"в Фестивале спортивных единоборств\nна призы Администрации ГБОУ СОШ № 352\nКрасносельского района Санкт-Петербурга":title);
        fields[4].setText(date.format(DateTimeFormatter.ofPattern("d MMMM uuuu 'года'",Locale.forLanguageTag("ru"))));
        fields[7].setText("ПО ПРОГРАММЕ");fields[10].setText("Главный судья");
        if(title.contains("352"))fields[11].setText("Павлов А.Ю.");
        fields[11].setPromptText("Фамилия и инициалы");
        search.setPromptText("Номер или категория");search.setPrefColumnCount(12);
        source.setPromptText("Завершённые и сданные пульки");
        search.textProperty().addListener((o,a,b)->filter());
        source.setOnAction(e->{if(!loading&&source.getValue()!=null)load(source.getValue());});
        person.setOnAction(e->{if(!loading&&person.getValue()!=null)select(person.getValue());});
        for(var c:List.of(person,source,fonts,profiles,block,printers)){c.setMaxWidth(Double.MAX_VALUE);c.setPrefWidth(220);c.setMinWidth(80);}
        var heading=new Label("Грамоты");heading.getStyleClass().add("page-title");
        HBox.setHgrow(source,Priority.ALWAYS);
        search.setMinWidth(60);
        var toolbar=ru.cus.client.ui.PageHeading.align(row(heading,search,source,button("Обновить",this::reload),button("Вручную",this::manual)));
        fonts.getItems().setAll("Times New Roman","Arial","Georgia","Segoe UI","Serif","SansSerif");fonts.setValue("Times New Roman");
        fonts.setOnAction(e->refresh.playFromStart());
        block.getItems().setAll(LABELS);block.setOnAction(e->syncBlock());block.getSelectionModel().selectFirst();
        for(var s:List.of(dx,dy,offset,position,size))s.valueProperty().addListener((o,a,b)->{
            if(loading)return;int i=block.getSelectionModel().getSelectedIndex();
            if(i>=0){xs[i]=offset.getValue();ys[i]=position.getValue();sizes[i]=size.getValue();}refresh.playFromStart();
        });
        profiles.setPromptText("Сохранённые макеты");
        profiles.setOnAction(e->{if(!loading&&profiles.getValue()!=null)restore(profiles.getValue());});
        profileName.setPromptText("Название макета");HBox.setHgrow(profileName,Priority.ALWAYS);
        var setup=new VBox(10,field("Макет бланка",profiles),row(profileName,button("Сохранить",this::save)),
                field("Шрифт",fonts),row(field("Сдвиг X, мм",dx),field("Сдвиг Y, мм",dy)),
                new Separator(),field("Текстовый блок",block),row(field("Сдвиг X, мм",offset),field("От верха, мм",position)),field("Кегль, пт",size),
                button("Сбросить отступы",()->{loading=true;xs=new double[Y.length];ys=Y.clone();sizes=SIZE.clone();dx.getValueFactory().setValue(0.0);dy.getValueFactory().setValue(0.0);syncBlock();render();}));
        var common=new VBox(10);
        for(int i:COMMON)common.getChildren().add(field(LABELS[i],fields[i]));
        common.getChildren().add(button("Сохранить макет",this::save));
        var details=new VBox(10,field("Призёр",person),status,field(LABELS[1],fields[1]),field(LABELS[2],fields[2]),
                new Separator(),field("Группа для комплекта",fields[5]),field("Возраст",fields[6]),field("Программа",fields[8]),field("Квалификация и вес",fields[9]));
        status.setWrapText(true);
        var tabs=new TabPane(panel("Грамота",details),panel("Общий текст",common),panel("Макет",setup));
        tabs.setMinWidth(310);tabs.setPrefWidth(385);
        enableDragging(tabs);
        var paper=new StackPane(preview);paper.setPadding(new Insets(12));paper.setMinSize(120,130);
        paper.setStyle("-fx-background-color:rgba(125,125,145,.18);-fx-background-radius:9;");
        preview.setPreserveRatio(true);preview.setSmooth(true);
        preview.fitWidthProperty().bind(paper.widthProperty().subtract(24));preview.fitHeightProperty().bind(paper.heightProperty().subtract(24));
        var split=new SplitPane(tabs,paper);split.setDividerPositions(.41);VBox.setVgrow(split,Priority.ALWAYS);
        printers.setPromptText("Выберите принтер");printers.setOnAction(e->{if(printers.getValue()!=null)printerName=printers.getValue();actions();});
        HBox.setHgrow(printers,Priority.ALWAYS);
        batch.getStyleClass().add("primary-button");
        var printBar=new FlowPane(8,8,test,one,batch);printBar.setAlignment(Pos.CENTER_RIGHT);
        getChildren().addAll(toolbar,split,notice,row(new Label("А4"),printers,button("⟳",this::discover),count),printBar);
        refresh.setOnFinished(e->render());
        manual();listProfiles();discover();
    }
    private void enableDragging(TabPane tabs){
        var origin=new double[4];
        preview.setCursor(javafx.scene.Cursor.HAND);
        Tooltip.install(preview,new Tooltip("Перетащите строку, чтобы изменить положение на бланке"));
        preview.setOnMousePressed(e->{
            origin[0]=Double.NaN;
            if(preview.getImage()==null)return;
            double x=e.getX()*210/preview.getBoundsInLocal().getWidth();
            double y=e.getY()*297/preview.getBoundsInLocal().getHeight();
            int hit=-1;double best=Double.MAX_VALUE;
            for(int i=0;i<fields.length;i++){
                if(fields[i].getText().isBlank())continue;
                double center=105+(i==10?-50:i==11?50:0)+dx.getValue()+xs[i];
                if(Math.abs(x-center)>(i>=10?42:90))continue;
                for(int l=0;l<fields[i].getText().split("\\R",-1).length;l++){
                    double distance=Math.abs(y-ys[i]-dy.getValue()-(l*1.3-.35)*sizes[i]/MM);
                    if(distance<best&&distance<sizes[i]/MM){best=distance;hit=i;}
                }
            }
            origin[0]=Double.NaN;
            if(hit<0)return;
            block.getSelectionModel().select(hit);
            origin[0]=e.getSceneX();origin[1]=e.getSceneY();origin[2]=xs[hit];origin[3]=ys[hit];
        });
        preview.setOnMouseDragged(e->{
            if(Double.isNaN(origin[0]))return;
            double x=origin[2]+(e.getSceneX()-origin[0])*210/preview.getBoundsInLocal().getWidth();
            double y=origin[3]+(e.getSceneY()-origin[1])*297/preview.getBoundsInLocal().getHeight();
            offset.getValueFactory().setValue(Math.round(x*2)/2.0);
            position.getValueFactory().setValue(Math.round(y*2)/2.0);
        });
        preview.setOnMouseReleased(e->{
            if(!Double.isNaN(origin[0])){tabs.getSelectionModel().select(2);render();}
        });
    }
    private void discover(){
        printers.setPromptText("Поиск принтеров…");
        CompletableFuture.supplyAsync(PrinterJob::lookupPrintServices).whenComplete((list,error)->javafx.application.Platform.runLater(()->{
            if(disposed)return;devices.clear();
            if(list!=null)for(var d:list)devices.put(d.getName(),d);
            printers.getItems().setAll(devices.keySet());printers.setValue(devices.containsKey(printerName)?printerName:null);
            printers.setPromptText(devices.isEmpty()?"Принтеры не найдены":"Выберите принтер");actions();
        }));
    }
    private void syncBlock(){
        int i=block.getSelectionModel().getSelectedIndex();if(i<0)return;
        loading=true;offset.getValueFactory().setValue(xs[i]);position.getValueFactory().setValue(ys[i]);size.getValueFactory().setValue(sizes[i]);loading=false;
    }
    private void listProfiles(){
        loading=true;
        try{
            if(Files.isDirectory(folder))try(var paths=Files.list(folder)){
                profiles.getItems().setAll(paths.map(p->p.getFileName().toString()).filter(n->n.endsWith(".json")).map(n->n.substring(0,n.length()-5)).sorted().toList());
            }
            String name=marks.get("profile","");if(profiles.getItems().contains(name)){profiles.setValue(name);restore(name);}
        }catch(Exception e){message("Не удалось прочитать список макетов.");}finally{loading=false;}
    }
    private void restore(String name){
        loading=true;
        try{
            Profile p=JSON.readValue(folder.resolve(name+".json").toFile(),Profile.class);
            if(p.offsets().length!=Y.length||p.positions().length!=Y.length||p.sizes().length!=Y.length)throw new IllegalArgumentException();
            xs=p.offsets();ys=p.positions();sizes=p.sizes();fonts.setValue(p.font());
            dx.getValueFactory().setValue(p.x());dy.getValueFactory().setValue(p.y());
            for(int i:COMMON)fields[i].setText(p.common().getOrDefault(i,""));
            profileName.setText(name);marks.put("profile",name);syncBlock();render();
        }catch(Exception e){message("Не удалось загрузить макет.");}finally{loading=false;}
    }
    private void save(){
        String name=profileName.getText().strip();
        if(name.isBlank())name="Основной";
        if(!name.matches("[\\p{L}\\p{N} _-]{1,60}")){message("Для названия используйте буквы, цифры, дефис или пробел.");return;}
        try{
            var common=new HashMap<Integer,String>();for(int i:COMMON)common.put(i,fields[i].getText());
            Files.createDirectories(folder);var tmp=Files.createTempFile(folder,"layout",".tmp");
            JSON.writeValue(tmp.toFile(),new Profile(fonts.getValue(),dx.getValue(),dy.getValue(),xs,ys,sizes,common));
            Files.move(tmp,folder.resolve(name+".json"),StandardCopyOption.REPLACE_EXISTING);
            marks.put("profile",name);listProfiles();message("Макет сохранён.");
        }catch(Exception e){message("Не удалось сохранить макет. Проверьте права на папку Diplomas.");}
    }
    @Override public void reload(){
        run(()->api.disciplines().thenCombine(api.brackets(false),(ds,bs)->List.of(ds,bs)),lists->{
            fresh=true;codes.clear();all.clear();
            for(var d:lists.get(0))codes.put(d.path("id").asText(),d.path("code").asText());
            for(var b:lists.get(1))if(ready(b))all.add(new Item(b));
            filter();message(all.isEmpty()?"Готовых пулек пока нет. Доступна ручная печать.":"");
            if(data!=null){
                var current=all.stream().filter(i->i.id().equals(data.id())).findFirst();
                if(current.isPresent())load(current.get());else manual();
            }
        },false);
    }
    private void filter(){
        loading=true;
        var q=search.getText().strip().toLowerCase(Locale.ROOT);
        source.getItems().setAll(all.stream().filter(i->i.toString().toLowerCase(Locale.ROOT).contains(q)).toList());
        source.setValue(data==null?null:all.stream().filter(i->i.id().equals(data.id())).findFirst().orElse(null));
        loading=false;
    }
    private CompletableFuture<DiplomaData> fetch(UUID id){
        var cache=Map.copyOf(codes);
        return api.bracket(id).thenCombine(api.results(id),(v,r)->DiplomaData.read(v,r,cache.get(v.path("bracket").path("disciplineId").asText())));
    }
    void fromBracket(JsonNode header,String code,String prize,Runnable back){
        var toolbar=(HBox)getChildren().getFirst();
        var caption=new Label(BracketCanvas.title(header));
        caption.setMinWidth(0);caption.setMaxWidth(Double.MAX_VALUE);HBox.setHgrow(caption,Priority.ALWAYS);
        toolbar.getChildren().setAll(button("← К пульке",back),caption);
        codes.put(header.path("disciplineId").asText(),code);
        requestedPrize=prize;
        load(new Item(header));
    }
    private String requestedPrize;
    private void load(Item item){
        message("");
        data=null;person.setValue(null);person.getItems().clear();edits.clear();clearFields();actions();
        run(()->fetch(item.id()),d->{
            fresh=true;data=d;DiplomaMarks.index(marks,d);filter();loading=true;
            fields[5].setText(d.group());fields[6].setText(d.age());fields[8].setText(d.program());fields[9].setText(d.division());
            for(var p:d.prizes())edits.put(p.key(),new String[]{p.name(),p.award()});
            person.getItems().setAll(d.prizes());person.setValue(d.prizes().stream().filter(p->p.key().equals(requestedPrize)).findFirst().orElse(d.prizes().getFirst()));loading=false;
            if(requestedPrize!=null){person.setDisable(true);batch.setVisible(false);batch.setManaged(false);one.getStyleClass().add("primary-button");}
            select(person.getValue());message(d.group().isBlank()?"Для этого возраста укажите группу вручную.":"");
        },false);
    }
    private void clearFields(){
        loading=true;for(int i:new int[]{1,2,5,6,8,9})fields[i].clear();loading=false;
        preview.setImage(null);count.setText("");status.setText("");
    }
    private void manual(){
        loading=true;source.setValue(null);data=null;edits.clear();
        var p=new Prize("manual","Произвольная грамота","",0);
        person.getItems().setAll(p);person.setValue(p);person.setDisable(true);
        clearFields();edits.put(p.key(),new String[]{"","ЗА 1 МЕСТО"});select(p);message("");
    }
    private void saveCurrent(){
        var p=person.getValue();if(p==null)return;
        edits.put(p.key(),new String[]{fields[1].getText(),fields[2].getText()});
    }
    private void select(Prize p){
        loading=true;person.setDisable(data==null);
        var pair=edits.get(p.key());fields[1].setText(pair[0]);fields[2].setText(pair[1]);loading=false;render();
    }
    private Page page(Prize p,boolean sample){
        var values=edits.get(p.key());
        var lines=new ArrayList<Line>();
        for(int i=0;i<fields.length;i++){
            String value=i==1?values[0]:i==2?values[1]:fields[i].getText();
            if(sample){
                if(i==1)value="ОБРАЗЕЦ • ТЕСТ ПЕЧАТИ";
                if(value.isBlank()&&i==5)value="СРЕДИ ЮНОШЕЙ";
                if(value.isBlank()&&i==6)value="10–11 ЛЕТ";
                if(value.isBlank()&&i==8)value="СПАРРИНГ";
                if(value.isBlank()&&i==9)value="8–7 ГЫП   ·   ДО 35 КГ";
            }
            int align=i==10?-1:i==11?1:0;
            double y=ys[i]+dy.getValue();
            for(String line:value.split("\\R",-1)){
                lines.add(new Line(line.strip(),105+align*83+dx.getValue()+xs[i],y,sizes[i],i!=3&&i!=4&&i<10,align,align==0?174:78));
                y+=sizes[i]*1.3/MM;
            }
        }
        return new Page(fonts.getValue(),List.copyOf(lines));
    }
    private void render(){
        var p=person.getValue();if(p==null||!edits.containsKey(p.key()))return;
        invalid=false;
        try{
            var im=page(p,false).preview();
            var fx=new WritableImage(im.getWidth(),im.getHeight());
            fx.getPixelWriter().setPixels(0,0,im.getWidth(),im.getHeight(),PixelFormat.getIntArgbInstance(),
                    im.getRGB(0,0,im.getWidth(),im.getHeight(),null,0,im.getWidth()),0,im.getWidth());
            preview.setImage(fx);
            long sent=data==null?0:data.prizes().stream().filter(a->marks.getBoolean(DiplomaMarks.key(data,a),false)).count();
            count.setText(data==null?"Ручной режим":"Отправлено с этого ПК  "+sent+" / "+data.prizes().size());
            status.setText(data==null?"Без привязки к пульке":marks.getBoolean(DiplomaMarks.key(data,p),false)?"✓ Отправлялась на печать":"");
            batch.setText(data==null?"Весь комплект":"Весь комплект ("+data.prizes().size()+")");
        }catch(IllegalArgumentException ex){invalid=true;preview.setImage(null);status.setText(ex.getMessage());}
        actions();
    }
    @Override protected void actions(){
        boolean off=invalid||person.getValue()==null||!devices.containsKey(printers.getValue());
        test.setDisable(off);one.setDisable(off);batch.setDisable(off||data==null);
    }
    private void print(boolean full,boolean sample){
        saveCurrent();render();if(invalid)return;
        var printer=devices.get(printers.getValue());if(printer==null)return;
        if(!sample&&fields[3].getText().isBlank()&&data!=null){message("Заполните название соревнований на вкладке «Общий текст».");return;}
        var d=data;
        var selected=full?d.prizes():List.of(person.getValue());
        if(!sample&&selected.stream().anyMatch(p->edits.get(p.key())[0].isBlank())){message("Укажите имя на грамоте.");return;}
        if(!sample&&d!=null&&(fields[5].getText().isBlank()||fields[9].getText().isBlank()||selected.stream().anyMatch(p->edits.get(p.key())[1].isBlank()))){
            message("Проверьте группу, квалификацию и места.");return;
        }
        var pages=selected.stream().map(p->page(p,sample)).toList();
        String summary=sample?"Пробная страница":String.join("\n",selected.stream().map(p->String.join("   ·   ",edits.get(p.key()))).toList());
        if(!sample)summary+="\n\n"+fields[5].getText()+"  "+fields[6].getText()+"\n"+fields[8].getText()+"  "+fields[9].getText();
        boolean repeat=!sample&&d!=null&&selected.stream().anyMatch(p->marks.getBoolean(DiplomaMarks.key(d,p),false));
        if(!ask(repeat?"Повторная печать":"Печать грамот",printer.getName()+"   ·   А4   ·   "+pages.size()+" стр.\n\n"+summary,"Печатать"))return;
        if(printer.getName().length()<=Preferences.MAX_VALUE_LENGTH)marks.put("printer",printer.getName());
        run(()->{
            var verified=sample||d==null?CompletableFuture.completedFuture(true):fetch(d.id()).thenApply(d::equals);
            return verified.thenApplyAsync(ok->ok?DiplomaPrint.send(printer,pages):"Результаты изменились. Обновите список.");
        },error->{
            if(!error.isEmpty()){message(error);return;}
            if(!sample&&d!=null){
                for(var p:selected)marks.putBoolean(DiplomaMarks.key(d,p),true);
                DiplomaMarks.index(marks,d);
            }
            render();message("Отправлено на печать · "+printer.getName()+" · "+pages.size()+" стр.");
        },false);
    }
}
