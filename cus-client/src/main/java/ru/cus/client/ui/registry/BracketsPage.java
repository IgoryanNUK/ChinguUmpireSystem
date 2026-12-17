package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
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
    private final ComboBox<String> filter=combo(List.of("Все","Готовы к жеребьёвке","Готовые пульки","В процессе","Завершённые","Сданные","Требуют решения"),x->x,"Все");
    private final ComboBox<String> disciplineFilter=combo(List.of("Все дисциплины"),x->x,"Все дисциплины"),ageFilter=combo(List.of("Все возрасты"),x->x,"Все возрасты"),sexFilter=combo(List.of("","MALE","FEMALE"),x->x.isBlank()?"Любой пол":sexName(x),""),formatFilter=combo(List.of("","OLYMPIC","ROUND"),x->x.isBlank()?"Любой формат":x.equals("ROUND")?"Круговая":"Олимпийская",""),matFilter=combo(List.of("Все доянги","Без доянга"),x->x,"Все доянги");
    private boolean draftDirty,polling;private TabPane currentTabs;
    private long lastPoll;
    private final CheckBox history=new CheckBox("История");
    private final Button refresh,drawAll;
    private final FlowPane top=new FlowPane(6,5);
    private Consumer<JsonNode> fightAction;
    private boolean orderSelected;private BracketCanvas.Viewport graphViewport=new BracketCanvas.Viewport();
    private List<Entry> all=List.of();private List<JsonNode> mats=List.of(),disciplines=List.of();private JsonNode settings,view,results;
    private boolean selecting;private UUID lastKey,initialBracket;private final boolean arbiter;private final UUID matId;
    public BracketsPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,boolean pendingFirst){this(api,dark,busy,expired,pendingFirst,null,null);}
    public BracketsPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,boolean pendingFirst,UUID initialBracket,UUID matId){
        super(api,dark,busy,expired);this.initialBracket=initialBracket;this.matId=matId;arbiter=matId!=null;
        refresh=button("Обновить",false,this::reload);drawAll=button("Жеребьёвка",true,this::drawVisible);drawAll.setVisible(!arbiter);drawAll.setManaged(!arbiter);if(pendingFirst)filter.setValue("Готовы к жеребьёвке");
        search.setPromptText("Номер, категория");HBox.setHgrow(search,Priority.ALWAYS);
        catalog.setMinWidth(0);catalog.setPrefWidth(225);detail.setMinSize(0,0);setSpacing(6);setPadding(new javafx.geometry.Insets(12));
        catalog.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{if(!selecting&&b!=null){if(draftDirty&&!discard()){selecting=true;catalog.getSelectionModel().select(a);selecting=false;return;}open(b);}});
        filter.valueProperty().addListener((o,a,b)->{if(!selecting)render();});search.textProperty().addListener((o,a,b)->{if(!draftDirty)render();});history.selectedProperty().addListener((o,a,b)->reload());
        for(var f:List.of(disciplineFilter,ageFilter,sexFilter,formatFilter,matFilter))f.valueProperty().addListener((o,a,b)->{if(!selecting&&!draftDirty)render();});
        FlowPane compactFilters=new FlowPane(4,4,disciplineFilter,ageFilter,sexFilter,formatFilter,matFilter,history);
        for(var f:List.of(disciplineFilter,ageFilter,sexFilter,formatFilter,matFilter)){f.setPrefWidth(155);f.setMinWidth(0);f.setMaxWidth(Double.MAX_VALUE);}
        TitledPane more=new TitledPane("Фильтры",compactFilters);more.setExpanded(false);more.setAnimated(false);
        filter.setMaxWidth(Double.MAX_VALUE);search.setMinWidth(0);
        VBox left=new VBox(5,search,filter,more,catalog);left.setMinWidth(166);left.setPrefWidth(232);VBox.setVgrow(catalog,Priority.ALWAYS);
        SplitPane split=new SplitPane(left,detail);split.getStyleClass().add("workflow-split");split.setDividerPositions(.20);VBox.setVgrow(split,Priority.ALWAYS);
        top.getChildren().addAll(label(arbiter?"Пульки доянга":"Пульки","section-title"),refresh,drawAll);
        getChildren().addAll(top,split,notice);
        if(arbiter){matFilter.setVisible(false);matFilter.setManaged(false);disciplineFilter.setVisible(false);disciplineFilter.setManaged(false);history.setVisible(false);history.setManaged(false);filter.getItems().remove("Готовы к жеребьёвке");}
    }
    public void navigation(Runnable back,Runnable toggle){
        if(back!=null)top.getChildren().addFirst(button("← К распределению",false,back));
        if(toggle!=null)top.getChildren().addFirst(button("Меню",false,toggle));
    }
    public void onFight(Consumer<JsonNode> action){fightAction=action;}
    public void selectBracket(UUID bracket){lastKey=bracket;render();}
    private void beginFight(JsonNode match){if(fightAction!=null&&view!=null&&canLeave()){var payload=com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();payload.set("detail",view);payload.set("match",match);fightAction.accept(payload);}}
    private Node catalogItem(Entry e){String info=e.pending()?"Утверждена · "+e.category().path("members").size()+" спортсменов":format(e.header())+" · "+state(t(e.header(),"status"))+" · "+matName(e.header());
        if(!e.pending()&&!e.header().path("currentRevision").asBoolean())info+=" · Устарела";
        VBox tile=item(arbiter?t(e.header(),"queuePosition")+". "+e.title():e.title(),info);
        if(arbiter){
            MenuItem up=new MenuItem("Выше в очереди"),down=new MenuItem("Ниже в очереди");
            int index=all.indexOf(e);up.setDisable(index<=0);down.setDisable(index<0||index>=all.size()-1);
            up.setOnAction(a->moveQueue(e,-1));down.setOnAction(a->moveQueue(e,1));
            ContextMenu menu=new ContextMenu(up,down);
            tile.setOnContextMenuRequested(a->{if(fresh&&!busy){menu.show(tile,a.getScreenX(),a.getScreenY());a.consume();}});
            Button more=new Button("⋯");more.getStyleClass().addAll("quiet-button","bracket-mini");more.setTooltip(new Tooltip("Изменить очередность"));more.setOnAction(a->{if(fresh&&!busy)menu.show(more,javafx.geometry.Side.BOTTOM,0,0);});
            var first=tile.getChildren().removeFirst();if(first instanceof Label l){l.setMinWidth(0);HBox.setHgrow(l,Priority.ALWAYS);}tile.getChildren().addFirst(row(first,more));
        }
        return tile;}
    private void moveQueue(Entry e,int delta){
        if(!arbiter||busy||!fresh||!discard())return;
        var ids=new ArrayList<>(all.stream().map(Entry::key).toList());int i=ids.indexOf(e.key()),j=i+delta;
        if(i<0||j<0||j>=ids.size())return;Collections.swap(ids,i,j);run(()->api.queue(matId,ids),v->{all=CategoryClient.nodes(v.path("brackets")).stream().map(b->new Entry(b,null)).toList();render();},true);
    }
    private String matName(JsonNode h){return mats.stream().filter(m->t(m,"id").equals(t(h,"matId"))).map(m->t(m,"name")).findFirst().orElse(t(h,"matId").isBlank()?"Без доянга":"Доянг");}
    private boolean discard(){if(!draftDirty)return true;if(!ask("Сбросить изменения пульки?","Несохранённые позиции или порядок боёв будут потеряны.","Сбросить"))return false;draftDirty=false;return true;}
    @Override public boolean canLeave(){return super.canLeave()&&discard();}
    @Override public void reload(){
        if(!discard())return;
        if(arbiter){run(()->api.queue(matId),n->{mats=List.of(n.path("mat"));all=CategoryClient.nodes(n.path("brackets")).stream().map(b->new Entry(b,null)).toList();fresh=true;render();},false);return;}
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
        List<Entry> visible=all.stream().filter(this::scope).filter(e->ru.cus.client.registry.RegistrationFields.norm(e.title()).contains(q)||!e.pending()&&t(e.header(),"number").equals(q)).filter(e->switch(f==null?"Все":f){case "Готовы к жеребьёвке"->e.pending();case "Готовые пульки"->!e.pending()&&t(e.header(),"status").equals("READY");case "В процессе"->!e.pending()&&t(e.header(),"status").equals("IN_PROGRESS");case "Завершённые"->!e.pending()&&t(e.header(),"status").equals("COMPLETED");case "Сданные"->!e.pending()&&t(e.header(),"status").equals("SUBMITTED");case "Требуют решения"->!e.pending()&&!e.header().path("currentRevision").asBoolean();default->true;}).toList();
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
        var c=e.category();var p=c.path("category").path("parameters");int n=c.path("members").size();
        CheckBox bronze=new CheckBox("Бой за третье место");bronze.setSelected(settings!=null&&settings.path("thirdPlaceMatch").asBoolean());bronze.setVisible(n>=5);bronze.setManaged(n>=5);
        VBox roster=new VBox(6);c.path("members").forEach(m->{var a=m.path("athlete");roster.getChildren().add(item(fio(a),t(a,"clubName")+" · "+t(a,"coachName")));});
        Button draw=button("Провести жеребьёвку",true,()->run(()->api.draw(e.key(),bronze.isSelected()),v->{lastKey=id(v.path("bracket"));selecting=true;filter.setValue("Все");selecting=false;reload();},true));
        draw.setDisable(!fresh||n<2);
        
        detail.getChildren().setAll(wrap(e.title(),"section-title"),wrap(sexName(t(p,"sex"))+" · "+ages(parse(p))+" лет · "+ranksLabel(parse(p)),"muted"),label(n+" спортсменов · "+(n==3||n==4?"Круговая система":"Олимпийская система"),"work-item-title"),new FlowPane(8,5,bronze,draw),scroll(roster));
    }
    private void showBracket(){
        JsonNode h=view.path("bracket");UUID bracket=id(h);boolean mutable=t(h,"status").equals("READY")&&h.path("currentRevision").asBoolean();boolean reorder=mutable||t(h,"status").equals("IN_PROGRESS");
        Label header=label(title(h),"section-title");header.setMinWidth(0);header.setMaxWidth(Double.MAX_VALUE);header.setTooltip(new Tooltip(header.getText()));HBox.setHgrow(header,Priority.ALWAYS);
        Label info=label(format(h)+" · "+state(t(h,"status"))+" · "+matName(h)+(h.path("currentRevision").asBoolean()?"":" · Устаревший состав"),"muted");info.setMinWidth(0);
        Editor editor=new Editor(mutable?(a,b)->run(()->api.swap(bracket,a,b),v->{view=v;showBracket();},true):null,
            mutable?match->run(()->api.corners(bracket,match),v->{view=v;showBracket();},true):null,
            fightAction==null?null:this::beginFight);
        Tab graph=new Tab(t(h,"format").equals("ROUND")?"Круговая система":"Сетка");graph.setContent(t(h,"format").equals("ROUND")?round(view,results,editor):olympic(view,editor,graphViewport));
        Tab order=new Tab("Порядок боёв");order.setContent(order(bracket,reorder));
        TabPane tabs=new TabPane(graph,order);currentTabs=tabs;tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);tabs.setMinSize(0,0);VBox.setVgrow(tabs,Priority.ALWAYS);
        if(orderSelected)tabs.getSelectionModel().select(order);
        tabs.getSelectionModel().selectedItemProperty().addListener((o,a,b)->orderSelected=b==order);
        MenuButton menu=new MenuButton("Действия");menu.getStyleClass().add("quiet-button");
        MenuItem cancel=new MenuItem("Отменить пульку…");cancel.setOnAction(e->{if(ask("Отменить пульку №"+t(h,"number")+"?","Номер останется в истории. Повторная жеребьёвка создаст новый номер.","Отменить"))run(()->api.cancel(bracket),v->reload(),true);});
        cancel.setDisable(!t(h,"status").equals("READY")||arbiter);menu.getItems().add(cancel);menu.setVisible(!arbiter);menu.setManaged(!arbiter);
        Button submit=button("Сдать пульку",true,()->{if(ask("Сдать пульку?","Пулька исчезнет из очереди доянга.","Сдать"))run(()->api.submit(bracket),v->reload(),true);});
        submit.setVisible(t(h,"status").equals("COMPLETED")&&arbiter);submit.setManaged(submit.isVisible());
        header.setMaxWidth(430);FlowPane bar=new FlowPane(9,4,header,info,menu,submit);bar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        detail.setSpacing(3);detail.getChildren().setAll(bar,tabs);
        if(results.path("places").size()>0){var a=athletes(view);MenuButton medals=new MenuButton("Места");results.path("places").forEach(p->medals.getItems().add(new MenuItem(t(p,"place")+" место · "+athlete(a,t(p,"entryId")))));bar.getChildren().add(medals);}
    }
    private Node order(UUID bracket,boolean editable){
        List<JsonNode> all=CategoryClient.nodes(view.path("matches")).stream().sorted(Comparator.comparingInt(m->m.path("executionOrder").asInt())).toList();var a=athletes(view);
        ListView<JsonNode> list=list(m->item("Бой №"+t(m,"number")+" · "+state(t(m,"status")),corner(m,"red",a)+" — "+corner(m,"blue",a)));list.getItems().setAll(all.stream().filter(m->!List.of("BYE","CANCELLED").contains(t(m,"status"))).toList());
        Button save=button("Сохранить порядок",true,()->run(()->api.order(bracket,orderedNumbers(all,list.getItems())),v->{view=v;draftDirty=false;showBracket();},true));save.setDisable(true);
        java.util.function.IntConsumer step=d->{int i=list.getSelectionModel().getSelectedIndex(),j=i+d;if(i<0||j<0||j>=list.getItems().size())return;Collections.swap(list.getItems(),i,j);list.getSelectionModel().select(j);markDraft();save.setDisable(false);};
        Button up=button("Выше",false,()->step.accept(-1)),down=button("Ниже",false,()->step.accept(1));up.setDisable(!editable);down.setDisable(!editable);
        if(fightAction!=null){list.setOnMouseClicked(e->{if(e.getClickCount()==2){var m=list.getSelectionModel().getSelectedItem();if(m!=null&&List.of("READY","IN_PROGRESS").contains(t(m,"status")))beginFight(m);}});}
        return new VBox(6,list,new FlowPane(6,5,up,down,button("Отмена",false,()->{draftDirty=false;showBracket();}),save));
    }
    static List<Integer> orderedNumbers(List<JsonNode> all,List<JsonNode> visible){
        var it=visible.iterator();return all.stream().map(m->List.of("BYE","CANCELLED").contains(t(m,"status"))?m:it.next()).map(m->m.path("number").asInt()).toList();
    }
    private void markDraft(){draftDirty=true;if(currentTabs!=null){Tab active=currentTabs.getSelectionModel().getSelectedItem();currentTabs.getTabs().forEach(t->t.setDisable(t!=active));}}
    @Override public void poll(){
        super.poll();
        if(!arbiter||busy||dialogOpen||disposed||polling||draftDirty||System.currentTimeMillis()-lastPoll<5000)return;
        polling=true;lastPoll=System.currentTimeMillis();
        api.queue(matId).whenComplete((q,error)->javafx.application.Platform.runLater(()->{polling=false;if(disposed||busy||dialogOpen||draftDirty)return;if(error!=null){fresh=false;message("Очередь не обновлена. Проверьте подключение.");actions();return;}
            var next=CategoryClient.nodes(q.path("brackets")).stream().map(b->new Entry(b,null)).toList();if(!next.equals(all)){all=next;fresh=true;render();}else if(!fresh){fresh=true;actions();}
        }));
    }
    @Override protected void actions(){refresh.setDisable(busy);detail.setDisable(!fresh||busy);int pending=pendingVisible().size();drawAll.setText("Жеребьёвка"+(pending>0?" ("+pending+")":""));drawAll.setDisable(!fresh||busy||pending==0);}
}
