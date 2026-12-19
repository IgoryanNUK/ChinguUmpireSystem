package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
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
    private final Consumer<UUID> star;
    private UUID marked;
    private JsonNode data;
    MatFightQueue(Runnable reload,Consumer<JsonNode> open,Consumer<UUID> star){
        super(9);this.open=open;this.star=star;setMinSize(0,0);
        Button refresh=button("⟳",false,reload);refresh.setTooltip(new Tooltip("Обновить очередь"));
        getChildren().addAll(row(label("Очередь боёв","section-title"),count,space(),refresh),list);
        list.setPlaceholder(label("Нет готовых боёв","muted"));VBox.setVgrow(list,Priority.ALWAYS);
    }
    void apply(JsonNode value){
        if(value.equals(data))return;data=value;marked=CategoryForms.uuid(value,"nextMatchId");
        UUID selected=list.getSelectionModel().getSelectedItem()==null?null:id(list.getSelectionModel().getSelectedItem().path("match"));
        var all=CategoryClient.nodes(value.path("fights"));list.getItems().setAll(all);all.stream().filter(f->id(f.path("match")).equals(selected)).findFirst().ifPresent(list.getSelectionModel()::select);
        count.setText(""+all.size());
    }
    private Node card(JsonNode f){
        var m=f.path("match");var h=f.path("bracket");boolean running="IN_PROGRESS".equals(t(m,"status"));UUID key=id(m);
        Label caption=wrap("№"+t(h,"number")+" / "+t(m,"number")+" · "+t(h,"categoryName"),"muted");
        Label red=wrap(fio(f.path("red")),"work-item-title"),blue=wrap(fio(f.path("blue")),"work-item-title");
        red.getStyleClass().add("ref-red");blue.getStyleClass().add("ref-blue");red.setMinWidth(0);blue.setMinWidth(0);HBox.setHgrow(red,Priority.ALWAYS);HBox.setHgrow(blue,Priority.ALWAYS);
        VBox info=new VBox(5,caption,row(blue,label("—","muted"),red));info.setMinWidth(0);HBox.setHgrow(info,Priority.ALWAYS);
        boolean selected=key.equals(marked);
        Button next=new Button(selected?"★":"☆");next.getStyleClass().addAll("quiet-button","next-star");if(selected)next.getStyleClass().add("marked");next.setTooltip(new Tooltip(selected?"Снять отметку следующего боя":"Отметить следующим"));next.setDisable(running);next.setOnAction(e->star.accept(selected?null:key));
        Button fight=button(running?"Открыть":"Провести",true,()->open.accept(f));fight.setMinWidth(Region.USE_PREF_SIZE);
        HBox line=row(WorkflowStatus.match(m),info,next,fight);line.getStyleClass().add("fight-queue-card");if(selected||running)line.getStyleClass().add("fight-queue-current");line.setAlignment(Pos.CENTER_LEFT);return line;
    }
    ScoreboardWindow.Prepared prepared(UUID active){
        if(data==null)return null;
        return CategoryClient.nodes(data.path("fights")).stream().filter(f->"READY".equals(t(f.path("match"),"status"))&&!Objects.equals(active,id(f.path("match")))).findFirst()
            .map(f->new ScoreboardWindow.Prepared("Пулька №"+t(f.path("bracket"),"number")+" · Бой №"+t(f.path("match"),"number"),fio(f.path("red")),fio(f.path("blue")),t(f.path("red"),"clubName"),t(f.path("blue"),"clubName"))).orElse(null);
    }
}
