package ru.cus.client.ui.tournaments;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import ru.cus.client.api.AuthClient;
import ru.cus.client.api.AuthClient.Role;
import ru.cus.client.api.AdministrationModels.*;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/** Tournament-scoped access page; only editing and confirmation are modal. */
final class AccessManagementDialog extends VBox {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());
    private final AuthClient api;
    private final AuthClient.Session session;
    private final UUID tournamentId;
    private final BooleanSupplier dark;
    private final Consumer<Boolean> busyChanged;
    private final Runnable onExpired;
    private boolean disposed, editorOpen;
    private final TableView<Mat> mats=new TableView<>();
    private final TableView<Grant> grants=new TableView<>();
    private final Button createMat=new Button("Добавить"),editMat=new Button("Изменить"),deleteMat=new Button("Удалить"),createCode=new Button("Создать код"),revokeCode=new Button("Отозвать"),refresh=new Button("Обновить");
    private final Label status=new Label();
    private AccessSnapshot data;
    private boolean busy, fresh=true;

    AccessManagementDialog(BooleanSupplier dark, AuthClient api, AuthClient.Session session,UUID tournamentId,AccessSnapshot data, Consumer<Boolean> busyChanged, Runnable onExpired) {
        this.dark=dark;this.api=api;this.session=session;this.tournamentId=tournamentId;
        this.busyChanged=busyChanged;this.onExpired=onExpired;
        getStyleClass().add("access-page");setSpacing(16);setPadding(new javafx.geometry.Insets(24));
        for(Button b:List.of(createMat,createCode))b.getStyleClass().add("primary-button");
        for(Button b:List.of(editMat,deleteMat,revokeCode,refresh))b.getStyleClass().add("quiet-button");
        mats.getColumns().setAll(column("№",m->Integer.toString(m.number()),60),column("Доянг",Mat::name,260),
                column("Состояние",m->m.enabled()?"Включён":"Отключён",145),column("Управление",m->m.controllerConnected()?"Активен":"Нет",135));
        grants.getColumns().setAll(column("Название",Grant::label,170),column("Роль",g->roleName(g.role()),140),
                column("Доянг",g->g.matId()==null?"—":this.data.matName(g.matId()),140),
                column("Действует до",g->DATE.format(g.expiresAt()),150),
                column("Состояние",g->g.revokedAt()!=null?"Отозван":g.valid()?"Действует":"Истёк",110));
        for(TableView<?> table:List.of(mats,grants)){
            table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);table.setMinHeight(120);table.setFixedCellSize(34);
        }
        mats.setPlaceholder(new Label("Нет доянгов"));grants.setPlaceholder(new Label("Нет кодов"));
        VBox matContent=new VBox(12,new HBox(8,createMat,editMat,deleteMat),mats);
        VBox codeContent=new VBox(12,new HBox(8,createCode,revokeCode),grants);
        VBox.setVgrow(mats,Priority.ALWAYS);VBox.setVgrow(grants,Priority.ALWAYS);
        Tab matTab=new Tab("Доянги",matContent);
        Tab codeTab=new Tab("Коды",codeContent);
        TabPane tabs=new TabPane(matTab,codeTab);tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        status.setWrapText(true);status.getStyleClass().add("muted");status.setVisible(false);status.setManaged(false);
        Label title=new Label("Доянги и коды");title.getStyleClass().add("page-title");
        Region space=new Region();HBox.setHgrow(space,Priority.ALWAYS);
        HBox heading=new HBox(10,title,space,refresh);ru.cus.client.ui.PageHeading.align(heading);
        VBox.setVgrow(tabs,Priority.ALWAYS);getChildren().setAll(heading,tabs,status);
        for(Button b:List.of(createMat,editMat,deleteMat,createCode,revokeCode,refresh))b.getStyleClass().add("tournament-action");
        mats.getSelectionModel().selectedItemProperty().addListener((o,a,b)->actions());
        grants.getSelectionModel().selectedItemProperty().addListener((o,a,b)->actions());
        deleteMat.getStyleClass().add("destructive-action");deleteMat.setOnAction(e->deleteMat());createMat.setOnAction(e->editMat(null));editMat.setOnAction(e->editMat(mats.getSelectionModel().getSelectedItem()));
        createCode.setOnAction(e->newCode());revokeCode.setOnAction(e->revoke());refresh.setOnAction(e->reload());
        render(data);
    }
    void dispose(){disposed=true;}
    boolean blocked(){return busy||editorOpen;}
    void refreshIfIdle(){if(!disposed&&!blocked())reload();}
    private <T> Optional<T> modal(Dialog<T> d){
        editorOpen=true;
        try{return d.showAndWait();}finally{editorOpen=false;}
    }
    private boolean confirm(String title,String message,String action){
        editorOpen=true;
        try{return StyledDialogs.confirm(this,dark.getAsBoolean(),title,message,action);}finally{editorOpen=false;}
    }
    private static <T> TableColumn<T,String> column(String title,Function<T,String> value,double width){
        TableColumn<T,String> column=new TableColumn<>(title);column.setCellValueFactory(c->new ReadOnlyStringWrapper(value.apply(c.getValue())));column.setPrefWidth(width);return column;
    }
    private static String roleName(Role r){return r==Role.ARBITER?"Арбитр":"Главный судья";}
    private void render(AccessSnapshot value){
        UUID selectedMat=mats.getSelectionModel().getSelectedItem()==null?null:mats.getSelectionModel().getSelectedItem().id();
        UUID selectedGrant=grants.getSelectionModel().getSelectedItem()==null?null:grants.getSelectionModel().getSelectedItem().id();
        data=value;fresh=true;mats.getItems().setAll(value.mats());grants.getItems().setAll(value.grants());grants.refresh();
        value.mats().stream().filter(m->m.id().equals(selectedMat)).findFirst().ifPresent(mats.getSelectionModel()::select);
        value.grants().stream().filter(g->g.id().equals(selectedGrant)).findFirst().ifPresent(grants.getSelectionModel()::select);
        actions();
    }
    private void actions(){
        boolean disabled=busy||!fresh;Mat mat=mats.getSelectionModel().getSelectedItem();Grant grant=grants.getSelectionModel().getSelectedItem();
        createMat.setDisable(disabled);editMat.setDisable(disabled||mat==null);deleteMat.setDisable(disabled||mat==null);createCode.setDisable(disabled);
        revokeCode.setDisable(disabled||grant==null||grant.revokedAt()!=null);refresh.setDisable(busy);

    }
    private void notice(String text){status.setText(text);status.setVisible(!text.isBlank());status.setManaged(!text.isBlank());}
    private <T> void run(Supplier<CompletableFuture<T>> task,Consumer<T> success,boolean mutation){
        if(disposed||busy)return;busy=true;busyChanged.accept(true);actions();if(mutation||!fresh)notice("Загрузка…");
        CompletableFuture<T> f;try{f=task.get();}catch(RuntimeException e){f=CompletableFuture.failedFuture(e);}
        f.whenComplete((value,error)->Platform.runLater(()->{
            if(disposed)return;
            busy=false;busyChanged.accept(false);actions();
            if(error==null){notice("");success.accept(value);}
            else {
                Throwable cause=AuthClient.unwrap(error);
                if(cause instanceof AuthClient.Failure fail&&fail.status()==401){onExpired.run();return;}
                fresh=false;actions();notice((cause instanceof AuthClient.Failure?cause.getMessage():"Не удалось выполнить операцию.")+
                        (mutation?" Обновите список перед повторным действием.":""));
            }
        }));
    }
    private void reload(){run(()->api.access(session,tournamentId),this::render,false);}

    private void deleteMat(){Mat old=mats.getSelectionModel().getSelectedItem();if(old==null)return;
        if(!confirm("Удалить доянг?",old.name()+" исчезнет из списка. Назначенные пульки вернутся в общий пул, коды доступа будут отозваны. Активный бой сначала нужно завершить.","Удалить"))return;
        run(()->api.deleteMat(session,tournamentId,old.id()).thenCompose(v->api.access(session,tournamentId)),this::render,true);
    }
    private void editMat(Mat old){
        Dialog<MatInput> editor=new Dialog<>();StyledDialogs.style(editor,this,dark.getAsBoolean());
        String title=old==null?"Новый доянг":"Изменить доянг";
        TextField name=new TextField(old==null?"Доянг "+(data.mats().stream().mapToInt(Mat::number).max().orElse(0)+1):old.name());
        name.setPromptText("Название");name.setAccessibleText("Название доянга");
        CheckBox enabled=new CheckBox("Включён");enabled.setSelected(old==null||old.enabled());
        Label hint=new Label("Отключение отзывает управляющий сеанс арбитра.");hint.getStyleClass().add("muted");hint.setWrapText(true);
        hint.setManaged(old!=null);hint.setVisible(old!=null);
        Label error=new Label();error.getStyleClass().add("startup-error");error.setWrapText(true);error.setManaged(false);error.setVisible(false);
        editor.getDialogPane().setContent(StyledDialogs.content(title,name,enabled,hint,error));
        ButtonType ok=new ButtonType(old==null?"Добавить":"Сохранить",ButtonBar.ButtonData.OK_DONE),cancel=new ButtonType("Отмена",ButtonBar.ButtonData.CANCEL_CLOSE);
        editor.getDialogPane().getButtonTypes().setAll(cancel,ok);MatInput[] result={null};
        editor.getDialogPane().lookupButton(ok).addEventFilter(javafx.event.ActionEvent.ACTION,e->{
            try{result[0]=new MatInput(name.getText(),enabled.isSelected());}
            catch(IllegalArgumentException ex){error.setText(ex.getMessage());error.setManaged(true);error.setVisible(true);StyledDialogs.resize(editor);e.consume();}
        });
        editor.setResultConverter(b->b==ok?result[0]:null);
        modal(editor).ifPresent(input->{
            if(old!=null&&old.enabled()&&!input.enabled()&&
                    !confirm("Отключить доянг?",old.name()+" — управляющий сеанс арбитра будет завершён.","Отключить"))return;
            run(()->api.saveMat(session,tournamentId,old==null?null:old.id(),input).thenCompose(v->api.access(session,tournamentId)),this::render,true);
        });
    }
    private void newCode(){
        Dialog<GrantInput> editor=new Dialog<>();StyledDialogs.style(editor,this,dark.getAsBoolean());
        ComboBox<Role> role=new ComboBox<>();role.getItems().setAll(Role.CHIEF_JUDGE,Role.ARBITER);role.setMaxWidth(Double.MAX_VALUE);
        role.setConverter(new javafx.util.StringConverter<>(){public String toString(Role r){return r==null?"":roleName(r);}public Role fromString(String x){return null;}});
        ComboBox<Mat> mat=new ComboBox<>();mat.getItems().setAll(data.mats().stream().filter(Mat::enabled).toList());mat.setMaxWidth(Double.MAX_VALUE);
        mat.setConverter(new javafx.util.StringConverter<>(){public String toString(Mat m){return m==null?"":m.name();}public Mat fromString(String x){return null;}});
        mat.setPromptText("Выберите доянг");
        Label matLabel=new Label("Доянг");matLabel.setLabelFor(mat);VBox matField=new VBox(5,matLabel,mat);
        TextField label=new TextField();label.setPromptText("Название (необязательно)");label.setAccessibleText("Название кода");
        TextField hours=new TextField("24");hours.setTextFormatter(new TextFormatter<String>(c->c.getControlNewText().matches("[0-9]{0,3}")?c:null));hours.setMaxWidth(Double.MAX_VALUE);
        role.valueProperty().addListener((o,a,b)->{boolean arb=b==Role.ARBITER;matField.setVisible(arb);matField.setManaged(arb);StyledDialogs.resize(editor);});
        role.setValue(Role.CHIEF_JUDGE);if(!mat.getItems().isEmpty())mat.getSelectionModel().selectFirst();
        Label roleLabel=new Label("Роль");roleLabel.setLabelFor(role);Label hourLabel=new Label("Действует, часов");hourLabel.setLabelFor(hours);
        Label error=new Label();error.setWrapText(true);error.getStyleClass().add("startup-error");error.setManaged(false);error.setVisible(false);
        editor.getDialogPane().setContent(StyledDialogs.content("Новый код",new VBox(5,roleLabel,role),matField,label,new VBox(5,hourLabel,hours),error));
        ButtonType ok=new ButtonType("Создать",ButtonBar.ButtonData.OK_DONE),cancel=new ButtonType("Отмена",ButtonBar.ButtonData.CANCEL_CLOSE);
        editor.getDialogPane().getButtonTypes().setAll(cancel,ok);GrantInput[] result={null};
        editor.getDialogPane().lookupButton(ok).addEventFilter(javafx.event.ActionEvent.ACTION,e->{
            try{
                Role r=role.getValue();Mat m=r==Role.ARBITER?mat.getValue():null;
                if(r==Role.ARBITER&&m==null)throw new IllegalArgumentException("Сначала создайте и включите доянг.");
                String name=label.getText().isBlank()?(m==null?roleName(r):m.name()):label.getText();
                if(hours.getText().isBlank())throw new IllegalArgumentException("Укажите срок от 1 до 168 часов.");
                result[0]=new GrantInput(r,m==null?null:m.id(),name,Integer.parseInt(hours.getText()));
            }catch(IllegalArgumentException ex){error.setText(ex.getMessage());error.setVisible(true);error.setManaged(true);StyledDialogs.resize(editor);e.consume();}
        });
        editor.setResultConverter(b->b==ok?result[0]:null);
        modal(editor).ifPresent(input->run(()->api.createGrant(session,tournamentId,input),created->{
            // Reveal once before fetching anything else; a refresh failure must not lose the code.
            showCode(created);fresh=false;actions();reload();
        },true));
    }
    private void showCode(CreatedGrant created){
        Dialog<Void> code=new Dialog<>();StyledDialogs.style(code,this,dark.getAsBoolean());
        Label digits=new Label(created.code());digits.getStyleClass().add("issued-code");
        Button copy=new Button("Копировать");copy.getStyleClass().add("quiet-button");copy.setOnAction(e->{ClipboardContent c=new ClipboardContent();c.putString(created.code());Clipboard.getSystemClipboard().setContent(c);});
        Label hint=new Label("Код показывается только сейчас. Передайте его судье.");hint.setWrapText(true);hint.getStyleClass().add("muted");
        HBox digitsRow=new HBox(14,digits,copy);digitsRow.setAlignment(Pos.CENTER_LEFT);
        code.getDialogPane().setContent(StyledDialogs.content(created.grant().label(),digitsRow,
                new Label("Действует до "+DATE.format(created.grant().expiresAt())),hint));
        ButtonType done=new ButtonType("Готово",ButtonBar.ButtonData.CANCEL_CLOSE);
        code.getDialogPane().getButtonTypes().add(done);code.getDialogPane().lookupButton(done).getStyleClass().add("primary-button");
        modal(code);
    }
    private void revoke(){
        Grant g=grants.getSelectionModel().getSelectedItem();if(g==null||g.revokedAt()!=null)return;
        if(!confirm("Отозвать код?",g.label()+" — код и связанные сеансы перестанут действовать.","Отозвать"))return;
        run(()->api.revokeGrant(session,tournamentId,g.id()).thenCompose(v->api.access(session,tournamentId)),this::render,true);
    }
}
