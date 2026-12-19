package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.input.*;
import ru.cus.client.api.CategoryClient;
import java.util.*;
import java.util.function.*;
import java.util.concurrent.*;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.ui.registry.WorkflowUi.*;
import static ru.cus.client.ui.registry.CategoryForms.*;
import static ru.cus.client.ui.registry.BracketCanvas.*;

/** Catalogue of actual brackets plus approved categories ready for drawing. */
public final class BracketsPage extends CategoryPage {
    private record Entry(JsonNode header,JsonNode category){boolean pending(){return header==null;}UUID key(){return id(pending()?category.path("category"):header);}String title(){return pending()?t(category.path("category").path("parameters"),"name"):BracketCanvas.title(header);}}
    private final ListView<Entry> catalog=list(this::catalogItem);
    private final VBox detail=new VBox(10);
    private final TextField search=text("");
    private final ComboBox<String> filter=combo(List.of("Все","К жеребьёвке","Сформированы","В процессе","Завершённые","Сданные","Требуют решения"),x->x,"Все");
    private final ComboBox<String> disciplineFilter=combo(List.of("Все дисциплины"),x->x,"Все дисциплины"),ageFilter=combo(List.of("Все возрасты"),x->x,"Все возрасты"),sexFilter=combo(List.of("","MALE","FEMALE"),x->x.isBlank()?"Любой пол":sexName(x),""),formatFilter=combo(List.of("","OLYMPIC","ROUND"),x->x.isBlank()?"Любой формат":x.equals("ROUND")?"Круговая":"Олимпийская",""),matFilter=combo(List.of("Все доянги","Без доянга"),x->x,"Все доянги");
    private boolean draftDirty,polling;private TabPane currentTabs;
    private long lastPoll;
    private final CheckBox history=new CheckBox("История");
    private final Button refresh,drawAll;
    private final HBox top=ru.cus.client.ui.PageHeading.align(new HBox());
    private Consumer<JsonNode> fightAction;
    private Consumer<UUID> nextAction;private UUID nextMatch;
    private boolean orderSelected;private BracketCanvas.Viewport graphViewport=new BracketCanvas.Viewport();
    private List<Entry> all=List.of();private List<JsonNode> mats=List.of(),disciplines=List.of();private JsonNode settings,view,results;
    private boolean selecting;private UUID lastKey,initialBracket;private final boolean arbiter;private final UUID matId;
    public BracketsPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,boolean pendingFirst){this(api,dark,busy,expired,pendingFirst,null,null);}
    public BracketsPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,boolean pendingFirst,UUID initialBracket,UUID matId){
        super(api,dark,busy,expired);this.initialBracket=initialBracket;this.matId=matId;arbiter=matId!=null;
        refresh=button("Обновить",false,this::reload);drawAll=button("Жеребьёвка",true,this::drawVisible);drawAll.setVisible(!arbiter);drawAll.setManaged(!arbiter);if(pendingFirst)filter.setValue("К жеребьёвке");
        search.setPromptText("Номер, категория");HBox.setHgrow(search,Priority.ALWAYS);
        catalog.setMinWidth(0);catalog.setPrefWidth(225);detail.setMinSize(0,0);setSpacing(6);setPadding(new javafx.geometry.Insets(24));
        catalog.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{if(!selecting&&b!=null){if(draftDirty&&!discard()){selecting=true;catalog.getSelectionModel().select(a);selecting=false;return;}open(b);}});
        filter.valueProperty().addListener((o,a,b)->{if(!selecting)render();});search.textProperty().addListener((o,a,b)->{if(!selecting&&!draftDirty)render();});history.selectedProperty().addListener((o,a,b)->reload());
        for(var f:List.of(disciplineFilter,ageFilter,sexFilter,formatFilter,matFilter))f.valueProperty().addListener((o,a,b)->{if(!selecting&&!draftDirty)render();});
        FlowPane compactFilters=new FlowPane(4,4,disciplineFilter,ageFilter,sexFilter,formatFilter,matFilter,history);
        for(var f:List.of(disciplineFilter,ageFilter,sexFilter,formatFilter,matFilter)){f.setPrefWidth(155);f.setMinWidth(0);f.setMaxWidth(Double.MAX_VALUE);}
        TitledPane more=new TitledPane("Фильтры",compactFilters);more.setExpanded(false);more.setAnimated(false);
        filter.setMaxWidth(Double.MAX_VALUE);filter.setMinWidth(0);search.setMinWidth(0);more.setMinWidth(0);compactFilters.setMinWidth(0);
        VBox left=new VBox(5,search,filter,more,catalog);left.setMinWidth(166);left.setPrefWidth(232);left.setMaxWidth(360);VBox.setVgrow(catalog,Priority.ALWAYS);
        SplitPane split=new SplitPane(left,detail);split.getStyleClass().add("workflow-split");split.setDividerPositions(.25);detail.setPadding(new javafx.geometry.Insets(8,3,8,10));VBox.setVgrow(split,Priority.ALWAYS);
        top.getChildren().addAll(label(arbiter?"Пульки доянга":"Пульки","page-title"),space(),refresh,drawAll);
        getChildren().addAll(top,split,notice);
        if(arbiter){matFilter.setVisible(false);matFilter.setManaged(false);disciplineFilter.setVisible(false);disciplineFilter.setManaged(false);history.setVisible(false);history.setManaged(false);filter.getItems().remove("К жеребьёвке");}
    }
    public void navigation(Runnable back,Runnable toggle){
        if(back!=null)top.getChildren().addFirst(button("← К распределению",false,back));
        // The regular sidebar remains accessible in this view.
    }
    private String diplomaEvent;
    private java.time.LocalDate diplomaDate;
    private DiplomaPage printing;
    public void enableDiplomas(String event,java.time.LocalDate date){
        diplomaEvent=event;diplomaDate=date;
    }
    public void onFight(Consumer<JsonNode> action){fightAction=action;}
    public void onNextFight(Consumer<UUID> action){nextAction=action;}
    public void setNextMatch(UUID match){
        if(Objects.equals(nextMatch,match))return;
        nextMatch=match;
        if(view!=null&&results!=null&&fresh&&!busy&&!draftDirty&&!disposed)showBracket();
    }
    public void selectBracket(UUID bracket){lastKey=bracket;render();}
    public void reloadSelecting(UUID bracket){
        if(bracket==null){reload();return;}
        lastKey=bracket;selecting=true;
        filter.setValue("Все");search.clear();ageFilter.setValue("Все возрасты");sexFilter.setValue("");formatFilter.setValue("");disciplineFilter.setValue("Все дисциплины");matFilter.setValue("Все доянги");selecting=false;
        reload();
    }
    private void beginFight(JsonNode match){
        if(fightAction==null||view==null||!canLeave())return;var h=view.path("bracket");if(List.of("SUBMITTED","CANCELLED").contains(t(h,"status"))||"READY".equals(t(h,"status"))&&!h.path("currentRevision").asBoolean())return;UUID bracket=id(h),mid=id(match);
        if(!arbiter&&t(h,"matId").isBlank()){
            var enabled=mats.stream().filter(m->m.path("enabled").asBoolean()).toList();if(enabled.isEmpty()){message("Сначала добавьте доянг.");return;}
            Form form=new Form();var choice=combo(enabled,m->t(m,"name"),enabled.getFirst());form.add("Доянг",choice);
            JsonNode mat=modal("Провести бой на доянге",form,choice::getValue);
            if(mat!=null)run(()->api.assignMat(bracket,id(mat)).thenCompose(v->api.bracket(bracket)),v->v.path("matches").forEach(m->{if(id(m).equals(mid))sendFight(v,m);}),true);
            return;
        }
        sendFight(view,match);
    }
    private void sendFight(JsonNode detail,JsonNode match){var payload=com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();payload.set("detail",detail);payload.set("match",match);payload.put("matName",matName(detail.path("bracket")));fightAction.accept(payload);}

    private String entryTitle(Entry e){
        if(!e.pending())return t(e.header(),"categoryName");
        String code=disciplines.stream().filter(d->t(d,"id").equals(discipline(e))).map(d->t(d,"code")).findFirst().orElse("");
        return displayName(parse(params(e)),code);
    }
    private Node catalogItem(Entry e){
        Label heading=wrap((arbiter?t(e.header(),"queuePosition")+". ":"")+entryTitle(e),"work-item-title");heading.setMinWidth(0);heading.setMinHeight(Region.USE_PREF_SIZE);heading.setTooltip(new Tooltip(heading.getText()));HBox.setHgrow(heading,Priority.ALWAYS);
        Label status=e.pending()?WorkflowStatus.category(true,e.category().path("members").size(),null):WorkflowStatus.bracket(e.header());
        String info=e.pending()?e.category().path("members").size()+" чел.":format(e.header())+(t(e.header(),"matId").isBlank()?"":" · "+matName(e.header()));
        VBox tile=new VBox(4,row(heading,status,DiplomaMarks.badge(api.tournamentId(),e.header())),label(info,"muted"));tile.setMinWidth(0);tile.setMinHeight(Region.USE_PREF_SIZE);
        if(arbiter){
            tile.setOnDragDetected(event->{if(!fresh||busy)return;var db=tile.startDragAndDrop(TransferMode.MOVE);var content=new ClipboardContent();content.putString("bracket:"+e.key());db.setContent(content);event.consume();});
            tile.setOnDragOver(event->{String v=event.getDragboard().getString();if(fresh&&!busy&&v!=null&&v.startsWith("bracket:")&&!v.equals("bracket:"+e.key())){event.acceptTransferModes(TransferMode.MOVE);if(!tile.getStyleClass().contains("drop-target"))tile.getStyleClass().add("drop-target");}event.consume();});
            tile.setOnDragExited(event->tile.getStyleClass().remove("drop-target"));
            tile.setOnDragDropped(event->{String v=event.getDragboard().getString();boolean ok=v!=null&&v.startsWith("bracket:")&&!v.equals("bracket:"+e.key());tile.getStyleClass().remove("drop-target");event.setDropCompleted(ok);event.consume();boolean after=tile.sceneToLocal(event.getSceneX(),event.getSceneY()).getY()>tile.getHeight()/2;if(ok)javafx.application.Platform.runLater(()->moveBefore(UUID.fromString(v.substring(8)),e.key(),after));});
            Tooltip.install(tile,new Tooltip("Перетащите пульку, чтобы поменять порядок"));
        }
        return tile;}
    private void moveBefore(UUID source,UUID target,boolean after){
        if(!arbiter||busy||!fresh||!discard())return;var ids=new ArrayList<>(all.stream().map(Entry::key).toList());
        if(!ids.remove(source)||!ids.contains(target))return;
        ids.add(ids.indexOf(target)+(after?1:0),source);run(()->api.queue(matId,ids),v->{all=CategoryClient.nodes(v.path("brackets")).stream().map(b->new Entry(b,null)).toList();render();},true);
    }
    private void moveQueue(Entry e,int delta){
        if(!arbiter||busy||!fresh||!discard())return;
        var ids=new ArrayList<>(all.stream().map(Entry::key).toList());int i=ids.indexOf(e.key()),j=i+delta;
        if(i<0||j<0||j>=ids.size())return;Collections.swap(ids,i,j);run(()->api.queue(matId,ids),v->{all=CategoryClient.nodes(v.path("brackets")).stream().map(b->new Entry(b,null)).toList();render();},true);
    }
    private String matName(JsonNode h){return mats.stream().filter(m->t(m,"id").equals(t(h,"matId"))).map(m->t(m,"name")).findFirst().orElse(t(h,"matId").isBlank()?"Без доянга":"Доянг");}
    private boolean discard(){if(!draftDirty)return true;if(!ask("Сбросить изменения пульки?","Несохранённые позиции или порядок боёв будут потеряны.","Сбросить"))return false;draftDirty=false;return true;}
    @Override public boolean canLeave(){return super.canLeave()&&(printing==null||printing.canLeave())&&discard();}
    @Override public void reload(){
        if(printing!=null)return;
        if(!discard())return;
        if(arbiter){run(()->api.queue(matId),n->{mats=List.of(n.path("mat"));nextMatch=uuid(n,"nextMatchId");all=CategoryClient.nodes(n.path("brackets")).stream().map(b->new Entry(b,null)).toList();fresh=true;render();},false);return;}
        run(()->api.brackets(history.isSelected()).thenCombine(api.total(),(b,t)->new Object[]{b,t}).thenCombine(api.mats(),(a,m)->new Object[]{a[0],a[1],m}).thenCombine(api.settings(),(a,s)->new Object[]{a[0],a[1],a[2],s}).thenCombine(api.setup(),(a,s)->new Object[]{a[0],a[1],a[2],a[3],s}),a->{
            List<JsonNode> headers=(List<JsonNode>)a[0];mats=(List<JsonNode>)a[2];settings=(JsonNode)a[3];disciplines=((CategoryClient.Setup)a[4]).disciplines();List<Entry> next=new ArrayList<>();
            for(var c:CategoryClient.nodes(((JsonNode)a[1]).path("categories")))if(c.path("approved").asBoolean()&&headers.stream().noneMatch(b->!t(b,"status").equals("CANCELLED")&&t(b,"categoryId").equals(t(c.path("category"),"id"))))next.add(new Entry(null,c));
            headers.forEach(b->next.add(new Entry(b,null)));all=List.copyOf(next);fresh=true;populateFilters();if(initialBracket!=null){lastKey=initialBracket;initialBracket=null;}render();
        },false);
    }
    private JsonNode params(Entry e){return e.pending()?e.category().path("category").path("parameters"):e.header();}
    private String discipline(Entry e){return t(e.pending()?e.category().path("category"):e.header(),"disciplineId");}
    private String disciplineName(Entry e){return disciplines.stream().filter(d->t(d,"id").equals(discipline(e))).map(d->t(d,"name")).findFirst().orElse("");}
    private void populateFilters(){
        selecting=true;
        var ds=new ArrayList<String>();ds.add("Все дисциплины");disciplines.forEach(d->ds.add(t(d,"name")));replaceChoices(disciplineFilter,ds);
        var ages=new ArrayList<String>();ages.add("Все возрасты");all.stream().map(this::params).sorted(Comparator.comparingInt(n->n.path("ageMin").asInt())).map(n->t(n,"ageMin").equals(t(n,"ageMax"))?t(n,"ageMin"):t(n,"ageMin")+"–"+t(n,"ageMax")).filter(x->!x.isBlank()&&!x.equals("–")).distinct().forEach(ages::add);replaceChoices(ageFilter,ages);
        var ms=new ArrayList<String>();ms.add("Все доянги");ms.add("Без доянга");mats.forEach(m->ms.add(t(m,"name")));replaceChoices(matFilter,ms);selecting=false;
    }
    private void replaceChoices(ComboBox<String> c,List<String> items){String old=c.getValue();c.getItems().setAll(items);c.setValue(items.contains(old)?old:items.getFirst());}
    private boolean scope(Entry e){
        var p=params(e);String d=disciplineFilter.getValue(),a=ageFilter.getValue(),sex=sexFilter.getValue(),f=formatFilter.getValue(),m=matFilter.getValue();
        if(d!=null&&!d.equals("Все дисциплины")&&!d.equals(disciplineName(e)))return false;
        if(a!=null&&!a.equals("Все возрасты")){String[] parts=a.split("–");int lo=Integer.parseInt(parts[0]),hi=Integer.parseInt(parts[parts.length-1]);if(p.path("ageMin").asInt()>hi||p.path("ageMax").asInt()<lo)return false;}
        if(sex!=null&&!sex.isBlank()&&!sex.equals(t(p,"sex")))return false;
        int n=e.pending()?e.category().path("members").size():0;String fmt=e.pending()?(n==3||n==4?"ROUND":"OLYMPIC"):t(e.header(),"format");if(f!=null&&!f.isBlank()&&!f.equals(fmt))return false;
        return m==null||m.equals("Все доянги")||m.equals(e.pending()?"Без доянга":matName(e.header()));
    }
    private void render(){
        String q=ru.cus.client.registry.RegistrationFields.norm(search.getText()),f=filter.getValue();
        List<Entry> visible=all.stream().filter(this::scope).filter(e->ru.cus.client.registry.RegistrationFields.norm(entryTitle(e)).contains(q)||!e.pending()&&t(e.header(),"number").equals(q)).filter(e->switch(f==null?"Все":f){case "К жеребьёвке"->e.pending();case "Сформированы"->!e.pending()&&t(e.header(),"status").equals("READY");case "В процессе"->!e.pending()&&t(e.header(),"status").equals("IN_PROGRESS");case "Завершённые"->!e.pending()&&t(e.header(),"status").equals("COMPLETED");case "Сданные"->!e.pending()&&t(e.header(),"status").equals("SUBMITTED");case "Требуют решения"->!e.pending()&&!e.header().path("currentRevision").asBoolean();default->true;}).toList();
        selecting=true;catalog.getItems().setAll(visible);Entry next=visible.stream().filter(e->Objects.equals(e.key(),lastKey)).findFirst().orElse(visible.isEmpty()?null:visible.getFirst());if(next!=null)catalog.getSelectionModel().select(next);else catalog.getSelectionModel().clearSelection();selecting=false;
        if(next!=null)open(next);else{detail.getChildren().setAll(wrap("Нет пулек или утверждённых категорий в выбранном разделе.","muted"));view=null;}actions();
    }
    private void open(Entry e){
        if(!Objects.equals(lastKey,e.key())){orderSelected=false;graphViewport=new BracketCanvas.Viewport();}lastKey=e.key();draftDirty=false;view=null;detail.getChildren().clear();
        if(e.pending()){showDraw(e);return;}
        // Called from run success while busy has already been cleared.
        run(()->api.bracket(e.key()).thenCombine(api.results(e.key()),(v,r)->new JsonNode[]{v,r}),v->{view=v[0];results=v[1];showBracket();},false);
    }
    private List<Entry> pendingVisible(){return catalog.getItems().stream().filter(Entry::pending).toList();}
    private void drawVisible(){
        var pending=pendingVisible();if(!fresh||busy||pending.isEmpty())return;
        boolean bronze=settings!=null&&settings.path("thirdPlaceMatch").asBoolean();
        if(pending.stream().anyMatch(e->e.category().path("members").size()>=5)){
            Form f=new Form();CheckBox box=new CheckBox("Бой за третье место");box.setSelected(bronze);f.add("Олимпийская сетка",box);
            Boolean choice=modal("Жеребьёвка "+pending.size()+" категорий",f,box::isSelected);if(choice==null)return;bronze=choice;
        }else if(!ask("Жеребьёвка "+pending.size()+" категорий?","Будут сформированы пульки только по видимым утверждённым категориям.","Провести"))return;
        boolean third=bronze;run(()->api.drawBatch(pending.stream().map(Entry::key).toList(),third),v->{selecting=true;filter.setValue("Все");selecting=false;if(v.isArray()&&!v.isEmpty())lastKey=id(v.get(0));reload();},true);
    }
    private void showDraw(Entry e){
        var c=e.category();int n=c.path("members").size();
        CheckBox bronze=new CheckBox("Бой за третье место");bronze.setSelected(settings!=null&&settings.path("thirdPlaceMatch").asBoolean());bronze.setVisible(n>=5);bronze.setManaged(n>=5);
        Label heading=wrap(entryTitle(e),"section-title");heading.setMinWidth(0);HBox.setHgrow(heading,Priority.ALWAYS);
        Button draw=button("Провести жеребьёвку",true,()->run(()->api.draw(e.key(),bronze.isSelected()),v->{lastKey=id(v.path("bracket"));selecting=true;filter.setValue("Все");selecting=false;reload();},true));draw.setDisable(!fresh||n<2);
        VBox header=surface(row(heading,WorkflowStatus.category(true,n,null)),label(n+" чел. · "+(n==3||n==4?"Круговая система":"Олимпийская система"),"muted"),new FlowPane(8,5,draw,bronze));header.setMinWidth(0);
        VBox roster=new VBox(5);c.path("members").forEach(m->{var a=m.path("athlete");Label name=wrap(fio(a),"work-item-title");VBox person=new VBox(2,name,wrap(t(a,"clubName")+" · "+t(a,"coachName"),"muted"));person.setMinWidth(0);HBox.setHgrow(person,Priority.ALWAYS);Label rank=label(ru.cus.client.registry.RegistrationFields.rankLabel(t(a,"technicalRank")),"muted");HBox line=row(person,rank);line.getStyleClass().add("draw-roster-row");roster.getChildren().add(line);});
        ScrollPane list=scroll(roster);list.setMinSize(0,0);VBox.setVgrow(list,Priority.ALWAYS);detail.setSpacing(10);detail.getChildren().setAll(header,label("Участники","work-item-title"),list);
    }
    private void changeBout(JsonNode h,Supplier<CompletableFuture<JsonNode>> request){
        UUID mat=uuid(h,"matId");
        if(mat==null||api.role()==ru.cus.client.api.AuthClient.Role.ARBITER){run(request,v->reload(),true);return;}
        run(()->api.mat(mat),m->{
            boolean connected=m.path("controllerConnected").asBoolean();
            if(connected&&!ask("Управление доянгом","На доянге есть управляющий сеанс. Продолжение может завершить сеанс другого арбитра.","Продолжить"))return;
            run(()->(connected?api.takeMatControl(mat):CompletableFuture.completedFuture(null)).thenCompose(v->request.get()),v->reload(),true);
        },false);
    }
    private void resetFight(JsonNode match){
        if(view==null||!canRepeat(match)||!discard())return;
        UUID bracket=id(view.path("bracket")),mid=id(match);
        if("IN_PROGRESS".equals(t(match,"status"))){
            run(()->api.attempts(bracket,mid),a->{
                UUID expected=a.stream().filter(x->"IN_PROGRESS".equals(t(x,"status"))).map(RegistryUi::id).findFirst().orElse(null);
                if(!ask("Отменить активную попытку?","Несохранённые счёт и таймер будут потеряны. Результаты остальных боёв сохранятся; этот бой станет доступен снова.","Отменить попытку"))return;
                run(()->api.recoverFight(bracket,mid,expected),v->reload(),true);
            },false);return;
        }
        run(()->api.resetPreview(bracket,mid),preview->{
            if(preview.path("runningBlocked").asBoolean()){message("Сначала завершите или отмените зависимый активный бой.");return;}
            var impacts=CategoryClient.nodes(preview.path("affected"));
            List<UUID> accepted=impacts.stream().map(i->uuid(i,"acceptedAttemptId")).filter(Objects::nonNull).toList();
            List<UUID> retired=impacts.stream().filter(i->i.path("retire").asBoolean()).map(i->uuid(i,"matchId")).toList();
            String affected=impacts.stream().filter(i->!t(i,"acceptedAttemptId").isBlank()||i.path("retire").asBoolean()).map(i->"№"+t(i,"number")).distinct().collect(java.util.stream.Collectors.joining(", "));
            if(!ask("Повторить бой №"+t(match,"number")+"?","Будут пересчитаны затронутые бои: "+affected+". Прежние результаты останутся в истории, но не будут учитываться в зачёте.","Повторить"))return;
            changeBout(view.path("bracket"),()->api.resetFight(bracket,mid,accepted,retired));
        },false);
    }
    private void correctResult(JsonNode match){
        if(view==null||!canCorrect(match)||!discard())return;
        var h=view.path("bracket");UUID bracket=id(h),mid=id(match);
        run(()->api.resetPreview(bracket,mid),preview->{
            if(preview.path("runningBlocked").asBoolean()){message("Сначала отмените зависимый активный бой.");return;}
            var impacts=CategoryClient.nodes(preview.path("affected"));List<UUID> accepted=impacts.stream().map(i->uuid(i,"acceptedAttemptId")).filter(Objects::nonNull).toList();List<UUID> retired=impacts.stream().filter(i->i.path("retire").asBoolean()).map(i->uuid(i,"matchId")).toList();
            var people=athletes(view);var result=match.path("result");boolean tul=t(h,"categoryName").startsWith("Туль");
            int max=tul?5:4;boolean fought=result.path("fought").asBoolean(true);Form f=new Form();
            var outcomes=new ArrayList<>(List.of("RED_WIN","BLUE_WIN"));if("ROUND".equals(t(h,"format"))&&!tul&&fought)outcomes.add("DRAW");
            var winner=combo(outcomes,v->switch(v){case "RED_WIN"->"Красный · "+corner(match,"red",people);case "BLUE_WIN"->"Синий · "+corner(match,"blue",people);default->"Ничья";},outcomes.contains(t(result,"outcome"))?t(result,"outcome"):outcomes.getFirst());
            Spinner<Integer> red=new Spinner<>(0,max,result.path("redScore").asInt()),blue=new Spinner<>(0,max,result.path("blueScore").asInt());
            f.add("Победитель",winner);if(fought){f.add("Голоса красного",red);f.add("Голоса синего",blue);}
            f.add("Последствия",wrap("Затронутые результаты: "+accepted.size()+". Старые попытки сохранятся в истории.","work-warning"));
            Map<String,Object> value=modal("Исправить результат боя №"+t(match,"number"),f,()->{
                if(fought&&red.getValue()+blue.getValue()>max)throw new IllegalArgumentException("Сумма голосов не может превышать "+max+".");
                Map<String,Object> fields=new LinkedHashMap<>();fields.put("outcome",winner.getValue());fields.put("redScore",fought?red.getValue():null);fields.put("blueScore",fought?blue.getValue():null);fields.put("decisionType",fought?"MANUAL_DECISION":t(result,"decisionType"));fields.put("fought",fought);fields.put("comment","Ручное исправление результата");fields.put("judges",List.of());return fields;
            });
            if(value!=null)changeBout(h,()->api.correctFight(bracket,mid,accepted,retired,value));
        },false);
    }
    private void chooseMat(JsonNode h,boolean reopen){
        var enabled=mats.stream().filter(m->m.path("enabled").asBoolean()).toList();
        if(enabled.isEmpty()){message("Нет доступных доянгов.");return;}
        Form form=new Form();var choice=combo(enabled,m->t(m,"name"),enabled.stream().filter(m->t(m,"id").equals(t(h,"matId"))).findFirst().orElse(enabled.getFirst()));form.add("Доянг",choice);
        JsonNode mat=modal(reopen?"Вернуть сданную пульку":"Назначить на доянг",form,choice::getValue);
        if(mat!=null)run(()->reopen?api.reopen(id(h),id(mat)):api.assignMat(id(h),id(mat)),v->reload(),true);
    }
    private void showBracket(){
        JsonNode h=view.path("bracket");UUID bracket=id(h);boolean mutable=t(h,"status").equals("READY")&&h.path("currentRevision").asBoolean();boolean reorder=mutable||t(h,"status").equals("IN_PROGRESS");
        Label header=wrap(t(h,"categoryName"),"section-title");header.setMinWidth(0);header.setMaxWidth(Double.MAX_VALUE);header.setTooltip(new Tooltip(header.getText()));HBox.setHgrow(header,Priority.ALWAYS);
        Label info=label(format(h)+" · "+matName(h),"muted");info.setMinWidth(0);
        Editor editor=new Editor(mutable?(a,b)->run(()->api.swap(bracket,a,b),v->{view=v;showBracket();},true):null,
            mutable?match->run(()->api.corners(bracket,match),v->{view=v;showBracket();},true):null,
            fightAction==null||"CANCELLED".equals(t(h,"status"))||"SUBMITTED".equals(t(h,"status"))?null:this::beginFight,canRepeatBracket(h)?this::resetFight:null,canRepeatBracket(h)?this::correctResult:null);
        if(nextAction!=null&&matId!=null&&matId.equals(uuid(h,"matId"))&&(!"READY".equals(t(h,"status"))||h.path("currentRevision").asBoolean())){editor.nextMatch=nextMatch;editor.markNext=nextAction;}
        Tab graph=new Tab(t(h,"format").equals("ROUND")?"Круговая система":"Сетка");graph.setContent(t(h,"format").equals("ROUND")?round(view,results,editor):olympic(view,editor,graphViewport));
        Tab order=new Tab("Порядок боёв");order.setContent(order(bracket,reorder));
        TabPane tabs=new TabPane(graph,order);currentTabs=tabs;tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);tabs.setMinSize(0,0);VBox.setVgrow(tabs,Priority.ALWAYS);
        if(orderSelected)tabs.getSelectionModel().select(order);
        tabs.getSelectionModel().selectedItemProperty().addListener((o,a,b)->orderSelected=b==order);
        Button cancel=button("Удалить пульку",false,()->{
            if(!discard())return;
            if(ask("Удалить пульку №"+t(h,"number")+"?","Пулька исчезнет из рабочих списков. Все её принятые результаты будут аннулированы, активная попытка — отменена. История сохранится.","Удалить"))run(()->api.cancel(bracket),v->reload(),true);
        });cancel.getStyleClass().add("destructive-action");cancel.setVisible(!arbiter&&!"CANCELLED".equals(t(h,"status")));cancel.setManaged(cancel.isVisible());
        String status=t(h,"status");boolean assigned=!t(h,"matId").isBlank(),active=CategoryClient.nodes(view.path("matches")).stream().anyMatch(m->"IN_PROGRESS".equals(t(m,"status")));
        Button returnButton=button(status.equals("SUBMITTED")?"Вернуть на доянг…":assigned?"Отозвать с доянга":"Назначить на доянг…",false,()->{
            if(!discard())return;
            if(status.equals("SUBMITTED"))chooseMat(h,true);
            else if(assigned){if(ask("Отозвать пульку №"+t(h,"number")+"?","Пулька вернётся в список без доянга. Результаты сохранятся.","Отозвать"))run(()->api.recall(bracket),v->reload(),true);}
            else chooseMat(h,false);
        });
        returnButton.setVisible(!arbiter&&!status.equals("CANCELLED"));returnButton.setManaged(returnButton.isVisible());
        returnButton.setDisable(active||(!assigned&&status.equals("READY")&&!h.path("currentRevision").asBoolean()));
        if(active)returnButton.setTooltip(new Tooltip("Сначала завершите или отмените активный бой"));
        Button submit=button("Сдать пульку",true,()->{if(ask("Сдать пульку?","Пулька исчезнет из очереди доянга.","Сдать"))run(()->api.submit(bracket),v->reload(),true);});
        submit.setVisible(t(h,"status").equals("COMPLETED")&&arbiter);submit.setManaged(submit.isVisible());
        header.setMaxWidth(430);FlowPane bar=new FlowPane(9,4,header,WorkflowStatus.bracket(h),info,returnButton,cancel,submit);bar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        detail.setSpacing(3);detail.getChildren().setAll(bar,tabs);
        if(results.path("unresolvedTies").size()>0&&canRepeatBracket(h)&&CategoryClient.nodes(view.path("matches")).stream().noneMatch(m->List.of("READY","WAITING","IN_PROGRESS").contains(t(m,"status")))){Button tie=button("Доп. бои",true,()->run(()->api.tiebreak(bracket),v->reload(),true));bar.getChildren().add(tie);}
        if(results.path("places").size()>0&&!status.equals("CANCELLED")){
            String code=disciplines.stream().filter(d->t(d,"id").equals(t(h,"disciplineId")))
                    .map(d->t(d,"code")).findFirst().orElse("");
            DiplomaData awards=null;
            if(diplomaEvent!=null&&DiplomaData.ready(h)){
                try{
                    awards=DiplomaData.read(view,results,code);
                    DiplomaMarks.index(DiplomaMarks.store(api.tournamentId()),awards);
                    catalog.refresh();
                }catch(IllegalArgumentException ex){message(ex.getMessage());}
            }
            if(awards!=null){
                bar.getChildren().add(2,DiplomaMarks.badge(api.tournamentId(),h));
                var print=button("Печать грамот",true,()->openDiplomas(h,code,null));
                bar.getChildren().add(print);
            }
            detail.getChildren().add(1,places(h,code,awards));
        }
    }
    private Node places(JsonNode header,String code,DiplomaData awards){
        var people=athletes(view);
        FlowPane strip=new FlowPane(8,6);
        strip.setPadding(new javafx.geometry.Insets(8,0,6,0));
        for(var result:CategoryClient.nodes(results.path("places")).stream()
                .sorted(Comparator.comparingInt(p->p.path("place").asInt())).toList()){
            int place=result.path("place").asInt();
            String entry=t(result,"entryId");
            var name=label(athlete(people,entry),"work-item-title");
            name.setTooltip(new Tooltip(name.getText()));name.setMaxWidth(186);name.setMinWidth(0);
            HBox.setHgrow(name,Priority.ALWAYS);
            var medal=new Label(""+place);
            String color=switch(place){case 1->"#F3C75B";case 2->"#CBD3E2";case 3->"#E7A271";default->"#B6ABDD";};
            medal.setStyle("-fx-background-color:"+color+";-fx-text-fill:#25202F;-fx-background-radius:15;-fx-font-weight:bold;");
            medal.setMinSize(27,27);medal.setAlignment(javafx.geometry.Pos.CENTER);
            var card=row(medal,name);
            card.setAccessibleText(place+" место · "+name.getText());
            card.setStyle("-fx-background-color:rgba(132,115,171,.10);-fx-background-radius:9;-fx-padding:6 9;");
            if(awards!=null&&place<=3){
                var p=awards.prizes().stream().filter(a->a.key().equals(entry)).findFirst().orElseThrow();
                boolean sent=DiplomaMarks.store(api.tournamentId()).getBoolean(DiplomaMarks.key(awards,p),false);
                var icon=DiplomaMarks.printer();
                if(sent)icon.setStroke(javafx.scene.paint.Color.web("#25A980"));
                var print=new Button("",icon);
                String hint=(sent?"Повторить печать · ":"Печать грамоты · ")+name.getText();
                print.setTooltip(new Tooltip(hint));print.setAccessibleText(hint);
                print.setStyle("-fx-padding:6;-fx-min-height:28;-fx-min-width:28;");
                print.setOnAction(e->openDiplomas(header,code,entry));
                card.getChildren().add(print);
            }
            strip.getChildren().add(card);
        }
        strip.setMinHeight(Region.USE_PREF_SIZE);
        return strip;
    }
    private void openDiplomas(JsonNode header,String code,String prize){
        if(printing!=null||busy||disposed||diplomaEvent==null)return;
        var original=List.copyOf(getChildren());
        var page=new DiplomaPage(api,dark,b->{busy=b;busyChanged.accept(b);},expired,api.tournamentId(),diplomaEvent,diplomaDate);
        printing=page;
        page.setPadding(javafx.geometry.Insets.EMPTY);
        VBox.setVgrow(page,Priority.ALWAYS);getChildren().setAll(page);
        page.fromBracket(header,code,prize,()->{
            if(!page.canLeave())return;
            page.dispose();printing=null;getChildren().setAll(original);
            catalog.refresh();lastKey=id(header);reload();
        });
    }
    @Override public void dispose(){
        if(printing!=null)printing.dispose();
        super.dispose();
    }
    private boolean canRepeatBracket(JsonNode h){return !"CANCELLED".equals(t(h,"status"));}
    private Node order(UUID bracket,boolean editable){
        List<JsonNode> all=CategoryClient.nodes(view.path("matches")).stream().sorted(Comparator.comparingInt(m->m.path("executionOrder").asInt())).toList();var a=athletes(view);
        ListView<JsonNode> list=list(m->{Label title=label("Бой №"+t(m,"number"),"work-item-title");HBox heading=row(title,space(),WorkflowStatus.match(m));if(nextAction!=null&&"READY".equals(t(m,"status"))&&(!"READY".equals(t(view.path("bracket"),"status"))||view.path("bracket").path("currentRevision").asBoolean()))heading.getChildren().add(BracketCanvas.nextStar(m,nextMatch,nextAction));return new VBox(4,heading,wrap(corner(m,"red",a)+" — "+corner(m,"blue",a),"muted"));});
        list.getItems().setAll(all.stream().filter(m->!List.of("BYE","CANCELLED").contains(t(m,"status"))).toList());
        java.util.function.BiConsumer<JsonNode,JsonNode> move=(source,target)->{
            if(!editable||source==null||target==null||source.equals(target)||busy)return;var visible=new ArrayList<>(list.getItems());int from=visible.indexOf(source),to=visible.indexOf(target);if(from<0||to<0)return;visible.remove(from);visible.add(to,source);
            run(()->api.order(bracket,orderedNumbers(all,visible)),v->{view=v;showBracket();},true);
        };
        list.setOnDragDetected(e->{var m=list.getSelectionModel().getSelectedItem();if(!editable||m==null||busy)return;var content=new ClipboardContent();content.putString("match:"+id(m));list.startDragAndDrop(TransferMode.MOVE).setContent(content);e.consume();});
        list.setOnDragOver(e->{if(editable&&e.getDragboard().hasString()&&e.getDragboard().getString().startsWith("match:"))e.acceptTransferModes(TransferMode.MOVE);e.consume();});
        list.setOnDragDropped(e->{String payload=e.getDragboard().getString();JsonNode source=payload==null?null:list.getItems().stream().filter(m->payload.equals("match:"+id(m))).findFirst().orElse(null);Node target=e.getPickResult().getIntersectedNode();while(target!=null&&!(target instanceof ListCell<?>))target=target.getParent();
            JsonNode dest=target instanceof ListCell<?> cell&&cell.getItem() instanceof JsonNode m?m:null;boolean ok=source!=null&&dest!=null&&!source.equals(dest);e.setDropCompleted(ok);e.consume();if(ok)javafx.application.Platform.runLater(()->move.accept(source,dest));});
        list.setOnKeyPressed(e->{if(e.isAltDown()&&(e.getCode()==KeyCode.UP||e.getCode()==KeyCode.DOWN)){int i=list.getSelectionModel().getSelectedIndex(),j=i+(e.getCode()==KeyCode.UP?-1:1);if(i>=0&&j>=0&&j<list.getItems().size())move.accept(list.getItems().get(i),list.getItems().get(j));e.consume();}});
        if(fightAction!=null){list.setOnMouseClicked(e->{if(e.getClickCount()==2){var m=list.getSelectionModel().getSelectedItem();if(m!=null&&List.of("READY","IN_PROGRESS").contains(t(m,"status")))beginFight(m);}});}
        Button repeat=button("↻ Повторить",false,()->resetFight(list.getSelectionModel().getSelectedItem()));repeat.setDisable(true);
        Button correct=button("Изменить результат",false,()->correctResult(list.getSelectionModel().getSelectedItem()));correct.setDisable(true);
        list.getSelectionModel().selectedItemProperty().addListener((o,x,y)->{repeat.setDisable(!canRepeatBracket(view.path("bracket"))||!canRepeat(y));correct.setDisable(!canRepeatBracket(view.path("bracket"))||!canCorrect(y));});
        VBox layout=new VBox(6,list,new FlowPane(6,5,repeat,correct));VBox.setVgrow(list,Priority.ALWAYS);return layout;
    }
    static List<Integer> orderedNumbers(List<JsonNode> all,List<JsonNode> visible){
        var it=visible.iterator();return all.stream().map(m->List.of("BYE","CANCELLED").contains(t(m,"status"))?m:it.next()).map(m->m.path("number").asInt()).toList();
    }
    private void markDraft(){draftDirty=true;if(currentTabs!=null){Tab active=currentTabs.getSelectionModel().getSelectedItem();currentTabs.getTabs().forEach(t->t.setDisable(t!=active));}}
    @Override public void poll(){
        if(printing!=null){printing.poll();return;}
        super.poll();
        if(!arbiter||busy||dialogOpen||disposed||polling||draftDirty||System.currentTimeMillis()-lastPoll<5000)return;
        polling=true;lastPoll=System.currentTimeMillis();
        api.queue(matId).whenComplete((q,error)->javafx.application.Platform.runLater(()->{polling=false;if(disposed||busy||dialogOpen||draftDirty)return;if(error!=null){fresh=false;message("Очередь не обновлена. Проверьте подключение.");actions();return;}
            var next=CategoryClient.nodes(q.path("brackets")).stream().map(b->new Entry(b,null)).toList();if(!next.equals(all)){nextMatch=uuid(q,"nextMatchId");all=next;fresh=true;render();}else {if(!fresh){fresh=true;actions();}setNextMatch(uuid(q,"nextMatchId"));}
        }));
    }
    @Override protected void actions(){refresh.setDisable(busy);detail.setDisable(!fresh||busy);int pending=pendingVisible().size();drawAll.setText("Жеребьёвка"+(pending>0?" ("+pending+")":""));drawAll.setDisable(!fresh||busy||pending==0);}
}
