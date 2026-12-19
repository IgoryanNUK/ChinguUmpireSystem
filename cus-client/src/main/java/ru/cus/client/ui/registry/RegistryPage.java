package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import ru.cus.client.api.*;
import ru.cus.client.api.RegistryClient.*;
import ru.cus.client.ui.tournaments.StyledDialogs;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.registry.RegistrationFields.*;

public final class RegistryPage extends VBox {
    private final RegistryClient api;
    private final BooleanSupplier dark;
    private final Consumer<Boolean> busyChanged;
    private final Runnable expired;
    private final VBox body=new VBox(12);
    private final Label message=wrap("","tournament-message"),count=label("","muted");
    private final Button refresh,importButton;
    private final TextField search=text("");
    private final ComboBox<String> clubFilter=combo(List.of("Все клубы"),s->s,"Все клубы");
    private final TabPane tabs=new TabPane();
    private final Map<Resource,TableView<JsonNode>> tables=new EnumMap<>(Resource.class);
    private final Map<Tab,Resource> resources=new HashMap<>();
    private final Map<Resource,List<Button>> actions=new EnumMap<>(Resource.class);
    private Data data;
    private String pendingNotice="";
    private boolean busy,disposed,dialogOpen,fresh,mutation,polling;
    private ImportPage importer;
    public RegistryPage(RegistryClient api,String tournament,BooleanSupplier dark,Consumer<Boolean> busyChanged,Runnable expired){
        super(16);this.api=api;this.dark=dark;this.busyChanged=busyChanged;this.expired=expired;
        getStyleClass().addAll("access-page","registry-page");setPadding(new Insets(24));
        refresh=button("Обновить",false,this::reload);importButton=button("Импорт заявки",true,this::startImport);
        Label title=label("Участники","page-title");title.setTooltip(new Tooltip(tournament));
        getChildren().addAll(ru.cus.client.ui.PageHeading.align(row(title,space(),refresh,importButton)),body,message);VBox.setVgrow(body,Priority.ALWAYS);
        search.setPromptText("Поиск по ФИО, клубу, тренеру");search.setPrefWidth(290);HBox.setHgrow(search,Priority.ALWAYS);
        clubFilter.setPrefWidth(200);clubFilter.setMaxWidth(230);
        setup(Resource.ATHLETES,"Реестр",List.of(col("ФИ",220,RegistryUi::fio),col("Клуб",145,n->t(n,"clubName")),col("Тренер",165,n->t(n,"coachName")),
            col("Возраст",82,n->t(n,"age")),col("Гып / дан",95,n->rankLabel(t(n,"technicalRank"))),col("Вес, кг",90,n->t(n,"declaredWeight")),
            col("Дата рождения",110,n->dateLabel(t(n,"birthDate"))),col("Пол",55,n->t(n,"sex").equals("MALE")?"М":"Ж"),col("Туль",160,n->discipline(n,"TUL")),col("Массоги",175,n->discipline(n,"SPARRING")),col("Факт., кг",80,n->t(n,"measuredWeight")),col("Разряд",100,n->t(n,"sportRank")),col("Допуск",105,n->status(t(n,"medicalStatus"))),col("Статус",125,n->status(t(n,"status")))));
        setup(Resource.CLUBS,"Клубы",List.of(col("Название",290,n->t(n,"name")),col("Сокращение",130,n->t(n,"shortName")),col("Регион",180,n->t(n,"region")),col("Участники",100,n->Long.toString(data.athletes().stream().filter(a->t(a,"clubId").equals(t(n,"id"))).count()))));
        setup(Resource.COACHES,"Тренеры",List.of(col("ФИО",320,RegistryUi::fio),col("Участники",100,n->Long.toString(data.athletes().stream().filter(a->t(a,"coachId").equals(t(n,"id"))).count()))));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE); VBox.setVgrow(tabs,Priority.ALWAYS);
        body.getChildren().addAll(row(search,clubFilter,count),tabs);
        search.textProperty().addListener((o,a,b)->render());clubFilter.valueProperty().addListener((o,a,b)->render());
        tabs.getSelectionModel().selectedItemProperty().addListener((o,a,b)->render());
        refreshState();
    }
    private void setup(Resource r,String name,List<TableColumn<JsonNode,String>> cols){
        TableView<JsonNode> table=table();table.getColumns().setAll(cols);tables.put(r,table);
        Button add=button("Добавить",true,()->edit(r,null)),edit=button("Изменить",false,()->edit(r,selected(r))),delete=button("Удалить",false,()->remove(r));delete.getStyleClass().add("danger-action");
        List<Button> tools=new ArrayList<>(List.of(add,edit,delete));HBox bar=row(add,edit);
        if(r==Resource.ATHLETES){Button entries=button("Дисциплины",false,this::entries);tools.add(entries);bar.getChildren().add(entries);}
        bar.getChildren().addAll(space(),delete);actions.put(r,tools);
        VBox box=new VBox(10,bar,table);Tab tab=new Tab(name,box);resources.put(tab,r);tabs.getTabs().add(tab);
        table.getSelectionModel().selectedItemProperty().addListener((o,a,b)->refreshState());
        table.setOnMouseClicked(e->{if(e.getClickCount()==2&&selected(r)!=null&&fresh&&!busy)edit(r,selected(r));});
    }
    private JsonNode selected(Resource r){return tables.get(r).getSelectionModel().getSelectedItem();}
    private String discipline(JsonNode athlete,String code){
        if(data==null)return "";
        JsonNode discipline=data.disciplines().stream().filter(d->code.equals(t(d,"code"))).findFirst().orElse(null);
        if(discipline==null)return "—";
        JsonNode entry=data.entries().stream().filter(e->t(e,"athleteId").equals(t(athlete,"id"))&&t(e,"disciplineId").equals(t(discipline,"id"))).findFirst().orElse(null);
        if(entry==null)return "—";
        String state=t(entry,"status");
        String category=data.categoryByEntry()==null?null:data.categoryByEntry().get(t(entry,"id"));
        if(category==null)return status(state);
        return List.of("REGISTERED","ADMITTED").contains(state)?category:category+" · "+status(state);
    }
    public void poll(){
        if(busy||dialogOpen||disposed||polling)return;
        // Check the session even while an unsaved application is being reviewed.
        polling=true;api.verify().whenComplete((same,error)->Platform.runLater(()->{
            polling=false;if(disposed||busy)return;
            if(error!=null){
                Throwable cause=AuthClient.unwrap(error);
                if(cause instanceof AuthClient.Failure f&&f.status()==401){expired.run();return;}
                fresh=false;notice("Связь с сервером не подтверждена.");if(importer!=null)importer.invalidate();refreshState();
            }else if(!same){fresh=false;notice("Соревнования сменились. Вернитесь к списку соревнований.");if(importer!=null)importer.invalidate();refreshState();}
        }));
    }
    public void reload(){
        if(importer!=null){importer.check();return;}
        run(api::load,v->{data=v;fresh=true;String before=clubFilter.getValue();List<String> clubs=new ArrayList<>();clubs.add("Все клубы");clubs.addAll(v.clubs().stream().map(n->t(n,"name")).distinct().sorted().toList());clubFilter.getItems().setAll(clubs);clubFilter.setValue(clubs.contains(before)?before:clubs.getFirst());notice(pendingNotice+(v.categoryByEntry()==null?(pendingNotice.isBlank()?"":"\n")+"Названия категорий не удалось загрузить. Показаны статусы заявок.":""));pendingNotice="";render();},false);
    }
    private void render(){
        if(data==null)return;Resource active=resources.get(tabs.getSelectionModel().getSelectedItem());if(active==null)return;
        clubFilter.setVisible(active==Resource.ATHLETES);clubFilter.setManaged(active==Resource.ATHLETES);
        search.setPromptText(active==Resource.ATHLETES?"Поиск по ФИО, клубу, тренеру":"Поиск");
        TableView<JsonNode> table=tables.get(active);JsonNode old=selected(active);String query=norm(search.getText());
        var filtered=data.list(active).stream().filter(n->norm(fio(n)+" "+t(n,"name")+" "+t(n,"shortName")+" "+t(n,"region")+" "+t(n,"clubName")+" "+t(n,"coachName")).contains(query))
                .filter(n->active!=Resource.ATHLETES||clubFilter.getValue()==null||clubFilter.getValue().equals("Все клубы")||clubFilter.getValue().equals(t(n,"clubName"))).toList();
        table.getItems().setAll(filtered);if(old!=null)filtered.stream().filter(n->id(n).equals(id(old))).findFirst().ifPresent(n->table.getSelectionModel().select(n));
        count.setText(filtered.size()+" / "+data.list(active).size());refreshState();
    }
    private void refreshState(){
        refresh.setDisable(busy);importButton.setDisable(busy||!fresh||importer!=null);
        for(var e:actions.entrySet()){List<Button> b=e.getValue();b.getFirst().setDisable(busy||!fresh);for(int i=1;i<b.size();i++)b.get(i).setDisable(busy||!fresh||selected(e.getKey())==null);}
    }
    public boolean blocked(){return busy||dialogOpen||(importer!=null&&importer.hasDraft());}
    public boolean canLeave(){
        if(busy||dialogOpen)return false;
        return importer==null||!importer.hasDraft()||confirm("Закрыть импорт?","Несохранённая заявка будет сброшена.","Закрыть");
    }
    public void dispose(){disposed=true;if(importer!=null)importer.dispose();}
    public boolean hasPendingMutation(){return mutation;}
    private void notice(String s){message.setText(s);message.setManaged(!s.isBlank());message.setVisible(!s.isBlank());}
    private boolean confirm(String title,String s,String action){dialogOpen=true;try{return StyledDialogs.confirm(this,dark.getAsBoolean(),title,s,action);}finally{dialogOpen=false;}}
    private void edit(Resource r,JsonNode n){
        if(!fresh||busy)return;
        Object input;dialogOpen=true;try{input=switch(r){case ATHLETES->athleteForm(n);case CLUBS->clubForm(n);case COACHES->coachForm(n);default->null;};}finally{dialogOpen=false;}
        if(input!=null)run(()->api.save(r,id(n),input),v->reload(),true);
    }
    private ClubInput clubForm(JsonNode n){
        Form f=new Form();TextField name=text(t(n,"name")),shortName=text(t(n,"shortName")),region=text(t(n,"region"));
        f.add("Название",name);f.add("Сокращение",shortName);f.add("Регион",region);
        return dialog(this,dark.getAsBoolean(),n==null?"Новый клуб":"Изменить клуб",f,()->new ClubInput(required(name.getText(),"название"),nullable(shortName.getText()),nullable(region.getText())));
    }
    private CoachInput coachForm(JsonNode n){
        Form f=new Form();TextField last=text(t(n,"lastName")),first=text(t(n,"firstName")),middle=text(t(n,"middleName"));
        f.add("Фамилия",last);f.add("Имя",first);f.add("Отчество",middle);
        return dialog(this,dark.getAsBoolean(),n==null?"Новый тренер":"Изменить тренера",f,()->new CoachInput(required(last.getText(),"фамилию"),required(first.getText(),"имя"),nullable(middle.getText())));
    }
    private AthleteInput athleteForm(JsonNode n){
        if(data.clubs().isEmpty()){notice("Сначала добавьте клуб во вкладке «Клубы» или импортируйте заявку.");return null;}
        Form f=new Form();TextField last=text(t(n,"lastName")),first=text(t(n,"firstName")),middle=text(t(n,"middleName")),birth=text(dateLabel(t(n,"birthDate"))),
                sport=text(t(n,"sportRank")),declared=text(t(n,"declaredWeight")),measured=text(t(n,"measuredWeight"));
        birth.setPromptText("ДД.ММ.ГГГГ");
        var sex=combo(List.of("MALE","FEMALE"),x->x.equals("MALE")?"Мужской":"Женский",n==null?null:t(n,"sex"));
        var rank=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,n==null?null:t(n,"technicalRank"));
        var club=combo(data.clubs(),x->t(x,"name")+(t(x,"region").isBlank()?"":" — "+t(x,"region")),data.lookup(Resource.CLUBS,t(n,"clubId")));
        List<JsonNode> coaches=new ArrayList<>();coaches.add(com.fasterxml.jackson.databind.node.NullNode.getInstance());coaches.addAll(data.coaches());
        var coach=combo(coaches,x->x.isNull()?"Без тренера":fio(x),data.lookup(Resource.COACHES,t(n,"coachId")));if(coach.getValue()==null)coach.setValue(coaches.getFirst());
        var med=combo(MEDICAL_STATUS,RegistryUi::status,n==null?"UNKNOWN":t(n,"medicalStatus"));var statusBox=combo(ATHLETE_STATUS,RegistryUi::status,n==null?"ACTIVE":t(n,"status"));
        f.add("Фамилия",last);f.add("Имя",first);f.add("Отчество",middle);f.add("Дата рождения",birth);f.add("Пол",sex);f.add("Гып / дан",rank);
        f.add("Спортивный разряд",sport);f.add("Вес заявленный, кг",declared);f.add("Вес фактический, кг",measured);f.add("Клуб",club);f.add("Тренер",coach);f.add("Мед. допуск",med);f.add("Статус",statusBox);
        return dialog(this,dark.getAsBoolean(),n==null?"Новый участник":"Изменить участника",f,()->{
            if(sex.getValue()==null||rank.getValue()==null||club.getValue()==null)throw new IllegalArgumentException("Выберите пол, квалификацию и клуб.");
            return new AthleteInput(required(last.getText(),"фамилию"),required(first.getText(),"имя"),nullable(middle.getText()),date(birth.getText()),sex.getValue(),rank.getValue(),nullable(sport.getText()),weight(declared.getText()),weight(measured.getText()),id(club.getValue()),coach.getValue()==null||coach.getValue().isNull()?null:id(coach.getValue()),med.getValue(),statusBox.getValue());
        });
    }
    private void remove(Resource r){
        JsonNode n=selected(r);if(n==null||!fresh||busy)return;
        String name=r==Resource.CLUBS?t(n,"name"):fio(n);
        if(confirm("Удалить запись?",name+(r==Resource.ATHLETES?"\nРегистрации и черновые назначения будут удалены. При наличии утверждённой категории или истории боёв сервер отклонит удаление.":"\nИспользуемую запись сервер не позволит удалить."),"Удалить"))
            run(()->api.delete(r,id(n)),v->reload(),true);
    }
    private void entries(){
        JsonNode athlete=selected(Resource.ATHLETES);if(athlete==null||!fresh||busy)return;
        List<JsonNode> existing=data.entries().stream().filter(e->t(e,"athleteId").equals(t(athlete,"id"))).toList();
        List<JsonNode> enabled=data.disciplines().stream().filter(d->d.path("enabled").asBoolean()&&t(d,"participantType").equals("INDIVIDUAL")).toList();
        Form f=new Form();
        // One explicit operation per dialog, avoiding partially applied multi-entry edits.
        record Choice(JsonNode discipline,JsonNode entry){}
        List<Choice> choices=new ArrayList<>();
        for(JsonNode e:existing){JsonNode d=data.lookup(Resource.DISCIPLINES,t(e,"disciplineId"));if(d!=null)choices.add(new Choice(d,e));}
        for(JsonNode d:enabled)if(existing.stream().noneMatch(e->t(e,"disciplineId").equals(t(d,"id"))))choices.add(new Choice(d,null));
        if(choices.isEmpty()){notice("Нет включённых индивидуальных дисциплин.");return;}
        var choice=combo(choices,c->t(c.discipline(),"name")+(c.entry()==null?" — не заявлен":" — "+status(t(c.entry(),"status"))),choices.getFirst());
        var states=combo(List.of("REGISTERED","ADMITTED","NO_SHOW","DISQUALIFIED","WITHDRAWN","DELETE"),s->s.equals("DELETE")?"Удалить регистрацию":status(s),"REGISTERED");
        Runnable sync=()->states.setValue(choice.getValue().entry()==null?"REGISTERED":t(choice.getValue().entry(),"status"));choice.valueProperty().addListener((o,a,b)->sync.run());sync.run();
        f.add("Дисциплина",choice);f.add("Статус",states);
        record Change(Choice choice,String state){}
        dialogOpen=true;Change change;try{change=dialog(this,dark.getAsBoolean(),fio(athlete),f,()->{
            if(choice.getValue().entry()==null&&states.getValue().equals("DELETE"))throw new IllegalArgumentException("Участник ещё не заявлен.");
            return new Change(choice.getValue(),states.getValue());});}finally{dialogOpen=false;}
        if(change==null)return;
        if(change.state().equals("DELETE")){
            if(confirm("Удалить регистрацию?",fio(athlete)+" — "+t(change.choice().discipline(),"name"),"Удалить"))run(()->api.delete(Resource.ENTRIES,id(change.choice().entry())),v->reload(),true);
        }else if(change.choice().entry()==null)
            run(()->api.save(Resource.ENTRIES,null,Map.of("athleteId",id(athlete),"disciplineId",id(change.choice().discipline()),"status",change.state())),v->reload(),true);
        else run(()->api.save(Resource.ENTRIES,id(change.choice().entry()),Map.of("status",change.state())),v->reload(),true);
    }
    void imported(int count){pendingNotice="Импортировано участников: "+count;}
    private void startImport(){
        if(!fresh||busy||importer!=null)return;
        importer=new ImportPage(this,api,data,dark,()->{importer.dispose();importer=null;body.getChildren().setAll(row(search,clubFilter,count),tabs);refresh.setVisible(true);refresh.setManaged(true);importButton.setVisible(true);importButton.setManaged(true);reload();});
        body.getChildren().setAll(importer);VBox.setVgrow(importer,Priority.ALWAYS);refresh.setVisible(false);refresh.setManaged(false);importButton.setVisible(false);importButton.setManaged(false);notice("");
        importer.chooseFile();
    }
    <T> void run(Supplier<CompletableFuture<T>> task,Consumer<T> success,boolean write){
        if(disposed||busy)return;busy=true;mutation=write;busyChanged.accept(true);refreshState();if(importer!=null)importer.setDisable(true);
        CompletableFuture<T> f;try{f=task.get();}catch(RuntimeException e){f=CompletableFuture.failedFuture(e);}
        f.whenComplete((v,e)->Platform.runLater(()->{
            if(disposed)return;busy=false;mutation=false;busyChanged.accept(false);if(importer!=null)importer.setDisable(false);
            if(e==null)success.accept(v);else{
                Throwable cause=AuthClient.unwrap(e);
                if(cause instanceof AuthClient.Failure fail&&fail.status()==401){expired.run();return;}
                if(write||importer==null)fresh=false;
                String error=cause instanceof AuthClient.Failure?cause.getMessage():cause instanceof java.io.IOException||cause instanceof IllegalArgumentException?cause.getMessage():"Не удалось выполнить операцию.";
                notice(error+(write?" Обновите данные перед повторным сохранением.":""));
                if(importer!=null&&write)importer.invalidate();
            }refreshState();
        }));
    }
}
