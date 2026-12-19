package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.input.*;
import ru.cus.client.api.CategoryClient;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.ui.registry.WorkflowUi.*;
import static ru.cus.client.ui.registry.BracketCanvas.*;

/** A board, not a matId editor. The full queue is always used for reordering. */
public final class DistributionPage extends CategoryPage {
    private final HBox columns=new HBox(12);
    private final TextField search=text("");
    private final Label overview=wrap("","muted");
    private final ComboBox<String> ageFilter=combo(List.of("Все возрасты"),x->x,"Все возрасты"),sexFilter=combo(List.of("","MALE","FEMALE"),x->x.isBlank()?"Любой пол":CategoryForms.sexName(x),"");
    private final ComboBox<String> discipline=combo(List.of("Все дисциплины"),x->x,"Все дисциплины");
    private final Button refresh;
    private final ScrollPane board=new ScrollPane(columns);
    private boolean dragging;
    public record ViewState(String discipline,String age,String sex,String search,UUID selected,double horizontal){}
    private ViewState initialState;
    public ViewState viewState(){return new ViewState(discipline.getValue(),ageFilter.getValue(),sexFilter.getValue(),search.getText(),selectedId,board.getHvalue());}
    public void restore(ViewState s){initialState=s;}
    private List<JsonNode> mats=List.of(),headers=List.of(),disciplines=List.of();
    private UUID selectedId;private Map<UUID,Integer> activeMatches=Map.of();private Consumer<UUID> openBracket;private Consumer<JsonNode> openMat;
    private boolean polling;private long version,lastPoll;
    public DistributionPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,Consumer<UUID> openBracket){
        super(api,dark,busy,expired);this.openBracket=openBracket;
        refresh=button("Обновить",false,this::reload);
        search.setPromptText("Номер или категория");search.setPrefWidth(200);
        search.textProperty().addListener((o,a,b)->render());discipline.valueProperty().addListener((o,a,b)->render());ageFilter.valueProperty().addListener((o,a,b)->render());sexFilter.valueProperty().addListener((o,a,b)->render());
        board.setFitToHeight(true);board.setPannable(false);board.getStyleClass().add("work-scroll");VBox.setVgrow(board,Priority.ALWAYS);
        board.viewportBoundsProperty().addListener((o,a,b)->sizeColumns());
        getChildren().addAll(ru.cus.client.ui.PageHeading.align(row(label("Распределение","page-title"),space(),refresh)),new FlowPane(7,6,discipline,ageFilter,sexFilter,search),overview,board,notice);actions();
    }
    public void onMat(Consumer<JsonNode> action){openMat=action;}
    private void sizeColumns(){int n=columns.getChildren().size();if(n==0)return;double min=225;double available=board.getViewportBounds().getWidth();double w=Math.max(min,(available-12*(n-1))/n);for(var node:columns.getChildren())if(node instanceof Region r){r.setMinWidth(min);r.setPrefWidth(w);r.setMaxWidth(w);}}
    private CompletableFuture<Object[]> fetch(){
        return api.brackets(false).thenCombine(api.mats(),(b,m)->new Object[]{b,m}).thenCombine(api.disciplines(),(a,d)->new Object[]{a[0],a[1],d}).thenCompose(a->{
            List<JsonNode> live=(List<JsonNode>)a[0];var calls=live.stream().filter(b->t(b,"status").equals("IN_PROGRESS")&&!t(b,"matId").isBlank()).map(b->api.bracket(id(b))).toList();
            return CompletableFuture.allOf(calls.toArray(CompletableFuture[]::new)).thenApply(v->{Map<UUID,Integer> running=new HashMap<>();calls.forEach(f->{var d=f.join();d.path("matches").forEach(m->{if(t(m,"status").equals("IN_PROGRESS"))running.put(id(d.path("bracket")),m.path("number").asInt());});});return new Object[]{a[0],a[1],a[2],running};});
        });
    }
    @Override public void reload(){version++;run(this::fetch,this::apply,false);}
    private void apply(Object[] a){
        headers=(List<JsonNode>)a[0];mats=(List<JsonNode>)a[1];disciplines=(List<JsonNode>)a[2];activeMatches=(Map<UUID,Integer>)a[3];fresh=true;
        var ds=new ArrayList<String>();ds.add("Все дисциплины");disciplines.forEach(d->ds.add(t(d,"name")));String prev=discipline.getValue();
        if(!discipline.getItems().equals(ds)){discipline.getItems().setAll(ds);discipline.setValue(ds.contains(prev)?prev:ds.getFirst());}
        var ages=new ArrayList<String>();ages.add("Все возрасты");headers.stream().sorted(Comparator.comparingInt(h->h.path("ageMin").asInt())).map(h->t(h,"ageMin").equals(t(h,"ageMax"))?t(h,"ageMin"):t(h,"ageMin")+"–"+t(h,"ageMax")).filter(x->!x.isBlank()&&!x.equals("–")).distinct().forEach(ages::add);String oldAge=ageFilter.getValue();if(!ageFilter.getItems().equals(ages)){ageFilter.getItems().setAll(ages);ageFilter.setValue(ages.contains(oldAge)?oldAge:ages.getFirst());}
        if(initialState!=null){
            ViewState restore=initialState;initialState=null;selectedId=restore.selected();search.setText(restore.search());if(discipline.getItems().contains(restore.discipline()))discipline.setValue(restore.discipline());if(ageFilter.getItems().contains(restore.age()))ageFilter.setValue(restore.age());if(sexFilter.getItems().contains(restore.sex()))sexFilter.setValue(restore.sex());Platform.runLater(()->board.setHvalue(restore.horizontal()));
        }
        if(selectedId!=null&&selected()==null)selectedId=null;
        render();message("");actions();
    }
    private boolean live(JsonNode b){return !List.of("SUBMITTED","CANCELLED").contains(t(b,"status"));}
    private String disciplineName(JsonNode b){return disciplines.stream().filter(d->t(d,"id").equals(t(b,"disciplineId"))).map(d->t(d,"name")).findFirst().orElse("");}
    private boolean visible(JsonNode b){String q=ru.cus.client.registry.RegistrationFields.norm(search.getText()),d=discipline.getValue(),a=ageFilter.getValue(),sex=sexFilter.getValue();if(a!=null&&!a.equals("Все возрасты")){String[] range=a.split("–");if(b.path("ageMin").asInt()>Integer.parseInt(range[range.length-1])||b.path("ageMax").asInt()<Integer.parseInt(range[0]))return false;}if(sex!=null&&!sex.isBlank()&&!sex.equals(t(b,"sex")))return false;return (d==null||d.equals("Все дисциплины")||d.equals(disciplineName(b)))&&(ru.cus.client.registry.RegistrationFields.norm(title(b)).contains(q)||t(b,"number").equals(q));}
    private List<JsonNode> queue(String mat){return headers.stream().filter(this::live).filter(b->t(b,"matId").equals(mat)).sorted(Comparator.comparingInt(b->b.path("queuePosition").asInt())).toList();}
    private JsonNode selected(){return headers.stream().filter(b->id(b).equals(selectedId)).findFirst().orElse(null);}
    private void render(){
        columns.getChildren().clear();var pool=queue("");columns.getChildren().add(column(null,pool));
        for(var mat:mats)if(mat.path("enabled").asBoolean()||!queue(t(mat,"id")).isEmpty())columns.getChildren().add(column(mat,queue(t(mat,"id"))));
        long submitted=headers.stream().filter(b->t(b,"status").equals("SUBMITTED")).count(),waiting=headers.stream().filter(b->t(b,"status").equals("COMPLETED")).count();
        overview.setText("Без назначения: "+pool.size()+" · Завершены, не сданы: "+waiting+" · Сданы: "+submitted);
        sizeColumns();actions();
    }
    private VBox column(JsonNode mat,List<JsonNode> queue){
        String name=mat==null?"Без доянга":t(mat,"name");long count=queue.stream().filter(this::visible).count();
        VBox body=new VBox(6);for(JsonNode b:queue)if(visible(b)){
            String info=format(b)+(activeMatches.containsKey(id(b))?" · Бой №"+activeMatches.get(id(b)):"");
            Label tileName=wrap(t(b,"categoryName"),"work-item-title");tileName.setMinWidth(0);HBox.setHgrow(tileName,Priority.ALWAYS);VBox tile=new VBox(5,row(tileName,WorkflowStatus.bracket(b),DiplomaMarks.badge(api.tournamentId(),b)),label(info,"muted"));tile.getStyleClass().add("queue-tile");if(id(b).equals(selectedId))tile.getStyleClass().add("queue-selected");tile.setMaxWidth(Double.MAX_VALUE);tile.setMaxHeight(Region.USE_PREF_SIZE);tile.setFocusTraversable(true);
            tile.setOnMouseClicked(e->{select(b,tile);if(e.getButton()==MouseButton.PRIMARY&&e.getClickCount()==2&&fresh&&!busy)openBracket.accept(id(b));});
            tile.setOnKeyPressed(e->{if(e.getCode()==KeyCode.ENTER&&fresh&&!busy)openBracket.accept(id(b));});
            ContextMenu menu=new ContextMenu();MenuItem open=new MenuItem("Открыть пульку");open.setOnAction(e->openBracket.accept(id(b)));menu.getItems().add(open);
            Menu move=new Menu("Перенести на");for(JsonNode target:mats)if(target.path("enabled").asBoolean()&&!t(target,"id").equals(t(b,"matId"))){MenuItem item=new MenuItem(t(target,"name"));item.setOnAction(e->assign(b,target));move.getItems().add(item);}
            move.setDisable(!canAssign(b)||move.getItems().isEmpty());menu.getItems().add(move);
            if(!t(b,"matId").isBlank()){MenuItem recall=new MenuItem("Отозвать с доянга");recall.setOnAction(e->recall(b));recall.setDisable(!canRecall(b));MenuItem up=new MenuItem("Выше в очереди"),down=new MenuItem("Ниже в очереди");up.setOnAction(e->reorder(b,-1));down.setOnAction(e->reorder(b,1));up.setDisable(queue.indexOf(b)==0);down.setDisable(queue.indexOf(b)==queue.size()-1);menu.getItems().addAll(up,down,recall);}
            tile.setOnContextMenuRequested(e->{if(fresh&&!busy){select(b,tile);showMenu(menu,tile,e.getScreenX(),e.getScreenY());e.consume();}});
            // An always-visible small menu beside each tile is the keyboard/click alternative to drag.
            Button more=button("⋯",false,()->{if(fresh&&!busy){select(b,tile);showMenu(menu,tile);}});more.getStyleClass().add("bracket-mini");more.setTooltip(new Tooltip("Действия с пулькой"));
            var first=tile.getChildren().removeFirst();if(first instanceof Label l){l.setMinWidth(0);HBox.setHgrow(l,Priority.ALWAYS);}if(first instanceof HBox h){h.getChildren().add(more);tile.getChildren().addFirst(h);}else tile.getChildren().addFirst(row(first,more));
            tile.setOnDragDetected(e->{if(!(canAssign(b)||canRecall(b))||!fresh||busy)return;dragging=true;Dragboard db=tile.startDragAndDrop(TransferMode.MOVE);ClipboardContent payload=new ClipboardContent();payload.putString(t(b,"id"));db.setContent(payload);e.consume();});
            tile.setOnDragDone(e->dragging=false);
            tile.setOnDragOver(e->{JsonNode source=dragged(e.getDragboard());if(fresh&&!busy&&source!=null&&canAssign(source)&&mat!=null&&t(source,"matId").equals(t(b,"matId"))&&!id(source).equals(id(b))){e.acceptTransferModes(TransferMode.MOVE);if(!tile.getStyleClass().contains("drop-target"))tile.getStyleClass().add("drop-target");e.consume();}});
            tile.setOnDragExited(e->tile.getStyleClass().remove("drop-target"));
            tile.setOnDragDropped(e->{JsonNode source=dragged(e.getDragboard());if(source!=null&&mat!=null&&t(source,"matId").equals(t(b,"matId"))&&!id(source).equals(id(b))&&canAssign(source)){tile.getStyleClass().remove("drop-target");e.setDropCompleted(true);e.consume();boolean after=tile.sceneToLocal(e.getSceneX(),e.getSceneY()).getY()>tile.getHeight()/2;Platform.runLater(()->reorderBefore(source,b,after));}});
            body.getChildren().add(tile);
        }
        if(body.getChildren().isEmpty())body.getChildren().add(label("Нет пулек","muted"));
        Label countLabel=label(count==queue.size()?queue.size()+" в очереди":count+" из "+queue.size(),"muted");
        javafx.scene.Node heading=wrap(name,"section-title");
        if(mat!=null&&openMat!=null){Button link=new Button(name+"  ›");link.getStyleClass().add("mat-link");link.setTooltip(new Tooltip("Открыть рабочее место доянга"));link.setOnAction(e->{if(fresh&&!busy)openMat.accept(mat);});heading=link;}
        VBox col=surface(row(heading,space(),countLabel),wrap(mat==null?"Готовые и отозванные пульки":mat.path("controllerConnected").asBoolean()?"Подключён":"Свободен","muted"));
        queue.stream().filter(b->activeMatches.containsKey(id(b))).forEach(b->{
            Label running=wrap((mat!=null&&!mat.path("controllerConnected").asBoolean()?"Незавершён":"Идёт")+" №"+t(b,"number")+" / бой №"+activeMatches.get(id(b)),"work-warning");
            Button recover=button("Снять с боя",false,()->recover(b));
            recover.getStyleClass().add("destructive-action");
            recover.setTooltip(new Tooltip("Отменить только незавершённую попытку, сохранив пульку"));
            col.getChildren().add(new FlowPane(5,4,running,recover));
        });col.getChildren().add(scroll(body));
        col.setMinWidth(225);col.setPrefWidth(300);HBox.setHgrow(col,Priority.ALWAYS);
        col.setOnDragOver(e->{JsonNode h=dragged(e.getDragboard());if(!busy&&fresh&&(mat==null?canRecall(h):canAssign(h))&&!Objects.equals(t(h,"matId"),mat==null?"":t(mat,"id"))){e.acceptTransferModes(TransferMode.MOVE);if(!col.getStyleClass().contains("drop-target"))col.getStyleClass().add("drop-target");}e.consume();});
        col.setOnDragExited(e->col.getStyleClass().remove("drop-target"));
        col.setOnDragDropped(e->{JsonNode h=dragged(e.getDragboard());boolean accepted=fresh&&!busy&&(mat==null?canRecall(h):canAssign(h))&&!Objects.equals(t(h,"matId"),mat==null?"":t(mat,"id"));col.getStyleClass().remove("drop-target");e.setDropCompleted(accepted);e.consume();if(accepted)Platform.runLater(()->{if(mat==null)recall(h);else assign(h,mat);});});
        return col;
    }
    private void select(JsonNode b,VBox tile){
        for(javafx.scene.Node n:columns.lookupAll(".queue-selected"))n.getStyleClass().remove("queue-selected");tile.getStyleClass().add("queue-selected");selectedId=id(b);actions();
    }
    private boolean canAssign(JsonNode b){return b!=null&&live(b)&&!activeMatches.containsKey(id(b))&&(!t(b,"status").equals("READY")||b.path("currentRevision").asBoolean());}
    private boolean canRecall(JsonNode b){return b!=null&&live(b)&&!t(b,"matId").isBlank()&&!activeMatches.containsKey(id(b));}
    private JsonNode dragged(Dragboard db){try{UUID id=UUID.fromString(db.getString());return headers.stream().filter(b->id.equals(id(b))).findFirst().orElse(null);}catch(Exception e){return null;}}
    private void assign(JsonNode b,JsonNode mat){if(!canAssign(b)||mat==null||!fresh||busy)return;selectedId=id(b);write(()->api.assignMat(id(b),id(mat)),"Пулька назначена.");}
    private void recall(JsonNode b){if(!canRecall(b)||!fresh||busy)return;selectedId=id(b);write(()->api.recall(id(b)),"Пулька возвращена.");}
    private void reorder(JsonNode b,int delta){if(b==null||!fresh||busy)return;String mat=t(b,"matId");if(mat.isBlank())return;
        var ids=new ArrayList<>(queue(mat).stream().map(RegistryUi::id).toList());int i=ids.indexOf(id(b)),j=i+delta;if(i<0||j<0||j>=ids.size())return;Collections.swap(ids,i,j);write(()->api.queue(UUID.fromString(mat),ids),"Приоритет изменён.");}
    private void reorderBefore(JsonNode source,JsonNode target,boolean after){String mat=t(source,"matId");if(mat.isBlank()||!fresh||busy)return;
        var ids=new ArrayList<>(queue(mat).stream().map(RegistryUi::id).toList());if(!ids.remove(id(source)))return;int pos=ids.indexOf(id(target));if(pos<0)return;ids.add(pos+(after?1:0),id(source));write(()->api.queue(UUID.fromString(mat),ids),"Приоритет изменён.");}
    private record Recovery(JsonNode match,UUID attempt){}
    private void recover(JsonNode bracket){
        if(!fresh||busy)return;UUID key=id(bracket);Integer number=activeMatches.get(key);if(number==null)return;
        run(()->api.bracket(key).thenCompose(detail->{
            var match=CategoryClient.nodes(detail.path("matches")).stream().filter(m->"IN_PROGRESS".equals(t(m,"status"))&&m.path("number").asInt()==number).findFirst().orElseThrow(()->new IllegalArgumentException("Бой уже изменился. Обновите распределение."));
            return api.attempts(key,id(match)).thenApply(attempts->new Recovery(match,attempts.stream().filter(a->"IN_PROGRESS".equals(t(a,"status"))).map(RegistryUi::id).findFirst().orElse(null)));
        }),r->{
            if(!ask("Снять активный бой №"+t(r.match(),"number")+"?","Текущая попытка будет отменена. Несохранённые счёт и таймер будут потеряны. Пулька и результаты остальных боёв сохранятся, бой снова станет доступен.","Снять с боя"))return;
            selectedId=key;write(()->api.recoverFight(key,id(r.match()),r.attempt()),"Активная попытка снята. Пульку можно переместить или продолжить.");
        },false);
    }
    private void write(Supplier<CompletableFuture<JsonNode>> f,String msg){version++;run(()->f.get().thenCompose(v->fetch()),a->{apply(a);message(msg);},true);}
    @Override protected void actions(){if(refresh!=null)refresh.setDisable(busy);}
    @Override public void poll(){
        super.poll();if(busy||dialogOpen||disposed||polling||dragging||System.currentTimeMillis()-lastPoll<5000)return;
        lastPoll=System.currentTimeMillis();polling=true;long v=version;
        fetch().whenComplete((a,e)->Platform.runLater(()->{polling=false;if(disposed||busy||dialogOpen||dragging||v!=version)return;if(e!=null){fresh=false;message("Связь не подтверждена. Очереди могут быть устаревшими.");actions();}else if(!headers.equals(a[0])||!mats.equals(a[1])||!activeMatches.equals(a[3]))apply(a);else if(!fresh){fresh=true;actions();}}));
    }
}
