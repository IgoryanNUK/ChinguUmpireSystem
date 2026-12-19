package ru.cus.client.ui.registry;

import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.util.function.Function;
import static ru.cus.client.ui.registry.RegistryUi.*;

final class WorkflowUi {
    private WorkflowUi(){}
    static VBox surface(Node... children){VBox box=new VBox(8,children);box.getStyleClass().add("work-surface");return box;}
    static ScrollPane scroll(Node node){ScrollPane s=new ScrollPane(node);s.setFitToWidth(true);s.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);s.getStyleClass().add("work-scroll");VBox.setVgrow(s,Priority.ALWAYS);return s;}
    static <T> ListView<T> list(Function<T,Node> content){
        ListView<T> view=new ListView<>();view.getStyleClass().add("work-list");view.setMinWidth(0);view.setPlaceholder(label("Нет записей","muted"));VBox.setVgrow(view,Priority.ALWAYS);
        view.setCellFactory(v->new ListCell<>(){@Override protected void updateItem(T item,boolean empty){super.updateItem(item,empty);setText(null);Node graphic=empty||item==null?null:content.apply(item);if(graphic instanceof Region region){region.setMinWidth(0);var width=javafx.beans.binding.Bindings.max(20,view.widthProperty().subtract(40));region.maxWidthProperty().bind(width);region.prefWidthProperty().bind(width);}setGraphic(graphic);}});
        return view;
    }
    static void showMenu(ContextMenu menu,Node owner,double x,double y){
        menu.getStyleClass().remove("dark");if(owner.getScene()!=null&&owner.getScene().getRoot().getStyleClass().contains("dark"))menu.getStyleClass().add("dark");
        menu.setOnShowing(e->{if(owner.getScene()!=null&&menu.getScene()!=null)menu.getScene().getStylesheets().setAll(owner.getScene().getStylesheets());});
        menu.show(owner,x,y);
    }
    static void showMenu(ContextMenu menu,Node owner){var bounds=owner.localToScreen(owner.getBoundsInLocal());if(bounds!=null)showMenu(menu,owner,bounds.getMinX(),bounds.getMaxY());}
    static VBox item(String title,String detail){return new VBox(4,wrap(title,"work-item-title"),wrap(detail,"muted"));}
    static VBox section(String title,Node... nodes){VBox b=new VBox(8,label(title,"section-title"));b.getChildren().addAll(nodes);return b;}
    static String sexShort(String s){return "MALE".equals(s)?"М":"FEMALE".equals(s)?"Ж":s;}
}
