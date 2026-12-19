package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.input.*;
import ru.cus.client.api.CategoryClient;
import ru.cus.client.ui.referee.ScoreboardWindow;
import java.util.*;
import java.util.function.*;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.ui.registry.WorkflowUi.*;

/** All actionable bouts on this mat, regardless of category or bracket. */
final class MatFightQueue extends VBox {
    private final ListView<JsonNode> list=list(this::card);
    private final Label count=label("","muted");
    private final Consumer<JsonNode> open;
    private final Consumer<List<UUID>> reorder;
    private final LocalFightOrder localOrder;
    private ListCell<?> hover;private boolean dragging;
    private UUID marked;
    private JsonNode data;
    MatFightQueue(Runnable reload,Consumer<JsonNode> open,Consumer<List<UUID>> reorder,LocalFightOrder localOrder){
        super(9);this.open=open;this.reorder=reorder;this.localOrder=localOrder;setMinSize(0,0);
        Button refresh=button("⟳",false,reload);refresh.setTooltip(new Tooltip("Обновить очередь"));
        getChildren().addAll(row(label("Очередь боёв","section-title"),count,space(),refresh),list);
        list.setPlaceholder(label("Нет готовых боёв","muted"));VBox.setVgrow(list,Priority.ALWAYS);installDrag();
    }
    void apply(JsonNode value){
        if(value.equals(data))return;data=value;marked=CategoryForms.uuid(value,"nextMatchId");render();
    }
    boolean reorder(List<UUID> proposed){
        if(!localOrder.set(proposed,readyIds(),marked))return false;
        render();return true;
    }
    private void render(){
        UUID selected=list.getSelectionModel().getSelectedItem()==null?null:id(list.getSelectionModel().getSelectedItem().path("match"));
        var all=CategoryClient.nodes(data.path("fights"));
        var ready=new LinkedHashMap<UUID,JsonNode>();
        var displayed=new ArrayList<JsonNode>();
        for(var f:all){if(ready(f))ready.put(matchId(f),f);else displayed.add(f);}
        localOrder.reconcile(List.copyOf(ready.keySet()),marked).forEach(id->displayed.add(ready.get(id)));
        list.getItems().setAll(displayed);
        displayed.stream().filter(f->matchId(f).equals(selected)).findFirst().ifPresent(list.getSelectionModel()::select);
        count.setText(""+displayed.size());
    }
    private Node card(JsonNode f){
        var m=f.path("match");var h=f.path("bracket");boolean running="IN_PROGRESS".equals(t(m,"status"));UUID key=id(m);
        Label caption=wrap("№"+t(h,"number")+" / "+t(m,"number")+" · "+t(h,"categoryName"),"muted");
        Label red=wrap(fio(f.path("red")),"work-item-title"),blue=wrap(fio(f.path("blue")),"work-item-title");
        red.getStyleClass().add("ref-red");blue.getStyleClass().add("ref-blue");red.setMinWidth(0);blue.setMinWidth(0);HBox.setHgrow(red,Priority.ALWAYS);HBox.setHgrow(blue,Priority.ALWAYS);
        VBox info=new VBox(5,caption,row(blue,label("—","muted"),red));info.setMinWidth(0);HBox.setHgrow(info,Priority.ALWAYS);
        boolean selected=key.equals(marked);
        Label next=label(selected?"★":"","next-indicator");next.setTooltip(new Tooltip("Следующий бой; отметка изменяется в сетке."));next.setVisible(selected);next.setManaged(selected);
        Button fight=button(running?"Открыть":"Провести",true,()->open.accept(f));fight.setMinWidth(Region.USE_PREF_SIZE);
        Label grip=label("⠿","muted");grip.setTooltip(new Tooltip("Перетащите бой на новое место"));grip.setVisible(!selected&&!running);grip.setManaged(!selected&&!running);
        HBox line=row(grip,WorkflowStatus.match(m),info,next,fight);line.getStyleClass().add("fight-queue-card");if(selected||running)line.getStyleClass().add("fight-queue-current");line.setAlignment(Pos.CENTER_LEFT);return line;
    }
    private static final String PREFIX="mat-fight:";
    private static UUID matchId(JsonNode f){return id(f.path("match"));}
    private static boolean ready(JsonNode f){return f!=null&&"READY".equals(t(f.path("match"),"status"));}
    private ListCell<?> cell(Node node){while(node!=null&&!(node instanceof ListCell<?>))node=node.getParent();return node instanceof ListCell<?> c?c:null;}
    private JsonNode item(ListCell<?> c){return c!=null&&c.getItem() instanceof JsonNode n?n:null;}
    private UUID dragId(Dragboard db){String text=db.getString();try{return text!=null&&text.startsWith(PREFIX)?UUID.fromString(text.substring(PREFIX.length())):null;}catch(IllegalArgumentException ex){return null;}}
    private List<UUID> readyIds(){return list.getItems().stream().filter(MatFightQueue::ready).map(MatFightQueue::matchId).toList();}
    private void clearHover(){if(hover!=null){hover.getStyleClass().removeAll("fight-drop-before","fight-drop-after");hover=null;}}
    private List<UUID> proposed(DragEvent e,ListCell<?> target){
        JsonNode f=item(target);UUID source=dragId(e.getDragboard());
        if(source==null||!ready(f))return List.of();
        boolean after=target.sceneToLocal(e.getSceneX(),e.getSceneY()).getY()>target.getHeight()/2;
        return FightQueueReorder.move(readyIds(),source,matchId(f),after,marked);
    }
    private void installDrag(){
        list.setOnDragDetected(e->{
            JsonNode f=item(cell(e.getPickResult().getIntersectedNode()));
            if(!ready(f)||Objects.equals(marked,matchId(f)))return;
            var db=list.startDragAndDrop(TransferMode.MOVE);var payload=new ClipboardContent();payload.putString(PREFIX+matchId(f));db.setContent(payload);dragging=true;e.consume();
        });
        list.setOnDragOver(e->{
            if(!dragging)return;ListCell<?> target=cell(e.getPickResult().getIntersectedNode());var order=proposed(e,target);
            clearHover();if(!order.isEmpty()){e.acceptTransferModes(TransferMode.MOVE);hover=target;boolean after=target.sceneToLocal(e.getSceneX(),e.getSceneY()).getY()>target.getHeight()/2;target.getStyleClass().add(after?"fight-drop-after":"fight-drop-before");}e.consume();
        });
        list.setOnDragExited(e->clearHover());
        list.setOnDragDropped(e->{
            var order=proposed(e,cell(e.getPickResult().getIntersectedNode()));clearHover();
            boolean ok=dragging&&!order.isEmpty();dragging=false;e.setDropCompleted(ok);e.consume();
            if(ok)javafx.application.Platform.runLater(()->reorder.accept(order));
        });
        list.setOnDragDone(e->{dragging=false;clearHover();});
    }
    List<ScoreboardWindow.Prepared> prepared(UUID active){return PreparationPlanner.select(list.getItems(),marked,active);}
}
