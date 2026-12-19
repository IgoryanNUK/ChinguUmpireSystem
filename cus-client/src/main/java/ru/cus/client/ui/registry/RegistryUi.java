package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import ru.cus.client.ui.tournaments.StyledDialogs;
import java.util.*;
import java.util.function.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import static ru.cus.client.registry.RegistrationFields.*;

final class RegistryUi {
    static String t(JsonNode n,String key){return n==null?"":n.path(key).asText("");}
    static UUID id(JsonNode n){return n==null?null:UUID.fromString(t(n,"id"));}
    static String fio(JsonNode n){return String.join(" ",List.of(t(n,"lastName"),t(n,"firstName"),n.has("technicalRank")||n.has("birthDate")?"":t(n,"middleName")).stream().filter(s->!s.isBlank()).toList());}
    static String dateLabel(String s){try{return LocalDate.parse(s).format(DateTimeFormatter.ofPattern("dd.MM.uuuu"));}catch(Exception e){return s;}}
    static Label label(String s,String style){Label l=new Label(s);l.getStyleClass().add(style);return l;}
    static Label wrap(String s,String style){Label l=label(s,style);l.setWrapText(true);l.setMaxWidth(Double.MAX_VALUE);return l;}
    static Button button(String s,boolean primary,Runnable action){Button b=new Button(s);b.getStyleClass().addAll(primary?"primary-button":"quiet-button","tournament-action");b.setOnAction(e->action.run());return b;}
    static TextField text(String s){TextField f=new TextField(s==null?"":s);f.setMaxWidth(Double.MAX_VALUE);return f;}
    static Region space(){Region r=new Region();HBox.setHgrow(r,Priority.ALWAYS);return r;}
    static HBox row(Node... children){HBox h=new HBox(8,children);h.setAlignment(Pos.CENTER_LEFT);return h;}
    static <T> TableColumn<T,String> col(String title,double width,Function<T,String> f){TableColumn<T,String> c=new TableColumn<>(title);c.setPrefWidth(width);c.setCellValueFactory(v->new ReadOnlyStringWrapper(f.apply(v.getValue())));
        c.setCellFactory(column->new TableCell<>(){@Override protected void updateItem(String item,boolean empty){super.updateItem(item,empty);setText(empty?null:item);setTooltip(empty||item==null||item.isBlank()?null:new Tooltip(item));}});
        return c;}
    static <T> TableView<T> table(){TableView<T> t=new TableView<>();t.setFixedCellSize(35);t.setPlaceholder(new Label("Нет записей"));t.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);VBox.setVgrow(t,Priority.ALWAYS);return t;}
    static <T> ComboBox<T> combo(List<T> values,Function<T,String> name,T selected){ComboBox<T> c=new ComboBox<>();c.getItems().setAll(values);c.setConverter(new StringConverter<>(){
        public String toString(T v){return v==null?"":name.apply(v);}public T fromString(String s){return null;}
    });c.setValue(selected);c.setMaxWidth(Double.MAX_VALUE);
        Tooltip tip=new Tooltip();tip.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(()->c.getValue()==null?"":name.apply(c.getValue()),c.valueProperty()));
        c.setTooltip(tip);
        c.setCellFactory(list->new ListCell<>(){@Override protected void updateItem(T item,boolean empty){super.updateItem(item,empty);String label=empty||item==null?"":name.apply(item);setText(label);setTooltip(label.isBlank()?null:new Tooltip(label));}});
        return c;}
    static final class Form {
        final GridPane grid=new GridPane();int index;
        Form(){grid.setHgap(16);grid.setVgap(8);ColumnConstraints c=new ColumnConstraints();c.setHgrow(Priority.ALWAYS);grid.getColumnConstraints().addAll(new ColumnConstraints(145),c);}
        void add(String title,Node node){Label l=label(title,"muted");l.setLabelFor(node);grid.addRow(index++,l,node);GridPane.setHgrow(node,Priority.ALWAYS);}
    }
    static <T> T dialog(Node owner,boolean dark,String title,Form form,Supplier<T> read){
        Dialog<T> dialog=new Dialog<>();StyledDialogs.style(dialog,owner,dark);dialog.setTitle(title);
        Label error=wrap("","startup-error");error.setManaged(false);error.setVisible(false);
        ScrollPane scroll=new ScrollPane(form.grid);scroll.setFitToWidth(true);scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);scroll.setPrefViewportHeight(Math.min(460,form.index*43));scroll.getStyleClass().add("registry-mapping");dialog.getDialogPane().setContent(StyledDialogs.content(title,scroll,error));dialog.getDialogPane().setPrefWidth(560);
        ButtonType ok=new ButtonType("Сохранить",ButtonBar.ButtonData.OK_DONE),cancel=new ButtonType("Отмена",ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(cancel,ok);
        Button submit=(Button)dialog.getDialogPane().lookupButton(ok);submit.getStyleClass().add("primary-button");
        class Result{T value;}Result result=new Result();
        submit.addEventFilter(javafx.event.ActionEvent.ACTION,e->{try{result.value=read.get();}catch(IllegalArgumentException ex){error.setText(ex.getMessage());error.setManaged(true);error.setVisible(true);StyledDialogs.resize(dialog);e.consume();}});
        dialog.setResultConverter(b->b==ok?result.value:null);return dialog.showAndWait().orElse(null);
    }
    static String status(String s){return switch(s){
        case "ACTIVE"->"Активен";case "REGISTERED"->"Заявлен";case "ADMITTED"->"Допущен";case "NOT_ADMITTED"->"Не допущен";case "UNKNOWN"->"Не указан";
        case "NO_SHOW"->"Неявка";case "DISQUALIFIED"->"Дисквалифицирован";case "WITHDRAWN"->"Снят";default->s;};}
    static final List<String> ATHLETE_STATUS=List.of("ACTIVE","NO_SHOW","DISQUALIFIED","WITHDRAWN");
    static final List<String> MEDICAL_STATUS=List.of("UNKNOWN","ADMITTED","NOT_ADMITTED");
    static final List<String> ENTRY_STATUS=List.of("REGISTERED","ADMITTED","NO_SHOW","DISQUALIFIED","WITHDRAWN");
}
