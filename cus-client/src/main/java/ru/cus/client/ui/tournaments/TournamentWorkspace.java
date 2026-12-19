package ru.cus.client.ui.tournaments;

import javafx.application.Platform;
import ru.cus.client.ui.BrandAssets;
import ru.cus.client.ui.CompactNavigation;
import ru.cus.client.ui.registry.RegistryPage;
import ru.cus.client.ui.registry.CategoryPage;
import ru.cus.client.ui.registry.CategoryRulesPage;
import ru.cus.client.ui.registry.TotalPage;
import ru.cus.client.ui.registry.BracketsPage;
import ru.cus.client.ui.registry.DistributionPage;
import ru.cus.client.ui.registry.MatWorkspace;
import ru.cus.client.ui.registry.LocalFightOrder;
import ru.cus.client.api.CategoryClient;
import ru.cus.client.api.RegistryClient;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import ru.cus.client.api.AuthClient;
import ru.cus.client.api.TournamentModels.*;
import ru.cus.client.api.AdministrationModels.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Real secretary workspace. It does not expose the demo role switcher or demo data. */
public final class TournamentWorkspace extends BorderPane {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private final AuthClient api;
    private final AuthClient.Session session;
    private final BooleanSupplier dark;
    private final Consumer<Boolean> busyChanged;
    private final Runnable expired;
    private final TableView<Tournament> table=new TableView<>();
    private final Label activeName=new Label("Загрузка…"), activeDates=new Label(), connection=new Label("Подключение…"), message=new Label();
    private final VBox detail=new VBox(10);
    private final Button create=button("Создать",true), open=button("Открыть",true), close=button("Закрыть текущие",false), refresh=button("Обновить",false);
    private final Button exit=button("Выйти",false);
    private final Button trash=button("Корзина",false),delete=button("Удалить",false),settingsButton=button("Настройки",false),
            edit=button("Изменить",false),accessButton=button("Доянги и коды",false);
    private Snapshot snapshot;
    private VBox tournamentPage;
    private BrandAssets brand;
    private AccessManagementDialog accessPage;
    private RegistryPage registryPage;
    private CategoryPage categoryPage;
    private final Button categoryNav=new Button("Положение"),totalNav=new Button("Категории");
    private Node workspaceSidebar;
    private DistributionPage.ViewState distributionState;
    private final Map<UUID,LocalFightOrder> fightOrders=new HashMap<>();
    private final Button diplomasNav=new Button("Грамоты"),bracketsNav=new Button("Пульки"),distributionNav=new Button("Распределение");
    private final Button registryNav=new Button("Участники");
    private final Button tournamentNav=new Button("Соревнования");
    private boolean busy, dialogOpen, disposed, fresh, mutationInProgress;
    private UUID preferredSelection;

    public TournamentWorkspace(AuthClient api,AuthClient.Session session,BooleanSupplier dark,
                               Consumer<Boolean> busyChanged,Runnable expired,Runnable logout) {
        this.api=api; this.session=session; this.dark=dark; this.busyChanged=busyChanged; this.expired=expired;
        getStyleClass().addAll("workspace","tournament-workspace");
        workspaceSidebar=sidebar();setLeft(workspaceSidebar);
        Label title=styled("Соревнования","page-title");
        Region spacer=new Region(); HBox.setHgrow(spacer,Priority.ALWAYS);
        HBox heading=new HBox(10,title,spacer,trash,refresh,create); ru.cus.client.ui.PageHeading.align(heading);
        activeName.getStyleClass().add("section-title"); activeName.setWrapText(true);
        activeDates.getStyleClass().add("muted"); activeDates.setWrapText(true);
        VBox activeText=new VBox(6,styled("ТЕКУЩИЕ СОРЕВНОВАНИЯ","eyebrow"),activeName,activeDates);
        HBox.setHgrow(activeText,Priority.ALWAYS);
        HBox active=new HBox(12,activeText,close); active.setAlignment(Pos.CENTER_LEFT); active.getStyleClass().add("panel");
        setupTable();
        detail.getStyleClass().add("panel"); detail.setMinWidth(245); detail.setPrefWidth(285); detail.setMaxWidth(325);
        VBox list=new VBox(0,table); list.getStyleClass().add("table-panel"); VBox.setVgrow(table,Priority.ALWAYS); HBox.setHgrow(list,Priority.ALWAYS);
        HBox content=new HBox(14,list,detail); VBox.setVgrow(content,Priority.ALWAYS);
        message.getStyleClass().add("tournament-message"); message.setWrapText(true); message.setVisible(false); message.setManaged(false);
        VBox main=new VBox(16,heading,active,content,message); main.setPadding(new Insets(24)); tournamentPage=main;setCenter(main);
        exit.setOnAction(e -> {if((registryPage==null||registryPage.canLeave())&&(categoryPage==null||categoryPage.canLeave()))logout.run();}); refresh.setOnAction(e -> refresh(true)); create.setOnAction(e -> create());
        open.setOnAction(e -> openSelected()); close.setOnAction(e -> closeActive());
        trash.setOnAction(e->showTrash());delete.setOnAction(e->deleteSelected());settingsButton.setOnAction(e->configureSelected());
        edit.setOnAction(e->editSelected());accessButton.setOnAction(e->configureAccess());
        delete.getStyleClass().add("danger-action");
        delete.setTooltip(new Tooltip("Закройте соревнования перед удалением."));
        table.getSelectionModel().selectedItemProperty().addListener((o,old,next) -> renderDetail());
        renderDetail(); actions();
    }
    private Node sidebar() {
        brand=new BrandAssets(true,dark.getAsBoolean());
        Button current=tournamentNav;current.setOnAction(e->showTournaments()); current.getStyleClass().addAll("nav-button","nav-selected"); current.setMaxWidth(Double.MAX_VALUE); current.setAlignment(Pos.CENTER_LEFT);
        Label eventName=wrapped("","muted");eventName.textProperty().bind(activeName.textProperty());
        CompactNavigation side=new CompactNavigation();
        Label role=styled("СЕКРЕТАРЬ","eyebrow");Separator topLine=new Separator();
        side.getChildren().addAll(brand,topLine,role,eventName,current);side.expandedOnly(brand,topLine,role,eventName);
        side.register(current,"Турнир");
        for(String name:List.of("Участники","Положение","Категории","Пульки","Распределение","Доянги и коды","Грамоты","Результаты")) {
            if(name.equals("Положение")||name.equals("Категории")){
                Button nav=name.equals("Положение")?categoryNav:totalNav;nav.getStyleClass().add("nav-button");nav.setMaxWidth(Double.MAX_VALUE);nav.setAlignment(Pos.CENTER_LEFT);nav.setOnAction(e->showCategory(nav==totalNav));side.getChildren().add(nav);side.register(nav,nav==diplomasNav?"Грамоты":nav==categoryNav?"Полож.":nav==totalNav?"Кат.":nav==bracketsNav?"Пульки":"Расп.");continue;
            }
            if(List.of("Пульки","Распределение","Грамоты").contains(name)){
                Button nav=name.equals("Грамоты")?diplomasNav:name.equals("Пульки")?bracketsNav:distributionNav;
                nav.getStyleClass().add("nav-button");nav.setMaxWidth(Double.MAX_VALUE);nav.setAlignment(Pos.CENTER_LEFT);nav.setOnAction(e->showWorkflow(nav,null));side.getChildren().add(nav);side.register(nav,nav==diplomasNav?"Грамоты":nav==categoryNav?"Полож.":nav==totalNav?"Кат.":nav==bracketsNav?"Пульки":"Расп.");continue;
            }
            if(name.equals("Участники")){registryNav.getStyleClass().add("nav-button");registryNav.setMaxWidth(Double.MAX_VALUE);registryNav.setAlignment(Pos.CENTER_LEFT);registryNav.setOnAction(e->showRegistry());side.getChildren().add(registryNav);side.register(registryNav,"Участ.");continue;}
            if(name.equals("Доянги и коды")){accessButton.getStyleClass().removeAll("quiet-button","tournament-action");accessButton.getStyleClass().add("nav-button");accessButton.setMaxWidth(Double.MAX_VALUE);accessButton.setAlignment(Pos.CENTER_LEFT);side.getChildren().add(accessButton);side.register(accessButton,"Доянги");continue;}
            Button b=new Button(name); b.getStyleClass().add("nav-button"); b.setDisable(true); b.setMaxWidth(Double.MAX_VALUE); b.setAlignment(Pos.CENTER_LEFT); side.getChildren().add(b);side.register(b,"Итоги");
        }
        Region filler=new Region(); VBox.setVgrow(filler,Priority.ALWAYS);
        connection.getStyleClass().add("muted"); connection.setWrapText(true);
        Label dot=new Label("●");dot.getStyleClass().add("muted");dot.setMaxWidth(Double.MAX_VALUE);dot.setAlignment(Pos.CENTER);
        dot.visibleProperty().bind(connection.visibleProperty().not());dot.managedProperty().bind(dot.visibleProperty());dot.textFillProperty().bind(connection.textFillProperty());dot.accessibleTextProperty().bind(connection.textProperty());
        Tooltip statusTip=new Tooltip();statusTip.textProperty().bind(connection.textProperty());Tooltip.install(dot,statusTip);
        exit.setMaxWidth(Double.MAX_VALUE); side.getChildren().addAll(filler,new Separator(),connection,dot,exit);
        side.expandedOnly(connection);side.register(exit,"Выход");return side;
    }
    public void updateTheme(){if(brand!=null)brand.setDark(dark.getAsBoolean());}
    private void setupTable() {
        TableColumn<Tournament,String> name=new TableColumn<>("Название"), date=new TableColumn<>("Даты"), state=new TableColumn<>("Состояние");
        name.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().name()));
        date.setCellValueFactory(c -> new ReadOnlyStringWrapper(dates(c.getValue())));
        state.setCellValueFactory(c -> new ReadOnlyStringWrapper(state(c.getValue())));
        name.setPrefWidth(240); date.setPrefWidth(180); state.setPrefWidth(120);
        name.setMinWidth(115); date.setMinWidth(95); state.setMinWidth(90);
        table.getColumns().setAll(name,date,state); table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Нет соревнований")); table.setMinWidth(330); table.setFixedCellSize(34);
        state.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String item,boolean empty) {
                super.updateItem(item,empty); getStyleClass().removeAll("status-good","status-warning"); setText(empty?null:item);
                if(!empty && "Открыты".equals(item)) getStyleClass().add("status-good");
                if(!empty && "Ошибка БД".equals(item)) getStyleClass().add("status-warning");
            }
        });
    }
    private String state(Tournament t) {
        if(snapshot!=null && t.id().equals(snapshot.activeId())) return "Открыты";
        if("FAILED".equals(t.databaseState())) return "Ошибка БД";
        if(!"READY".equals(t.databaseState())) return "Не готовы";
        return switch(t.status()) {case "ARCHIVED" -> "Архив"; case "COMPLETED" -> "Завершены"; case "DRAFT" -> "Черновик"; default -> "Закрыты";};
    }
    private void renderDetail() {
        Tournament t=table.getSelectionModel().getSelectedItem();
        if(settingsButton.getParent() instanceof HBox oldTools) oldTools.getChildren().clear();
        detail.getChildren().clear();
        detail.getChildren().add(styled("Сведения","section-title"));
        if(t==null) { detail.getChildren().add(wrapped("Выберите соревнования в списке.","muted")); actions(); return; }
        boolean selectedIsActive=snapshot!=null&&t.id().equals(snapshot.activeId());
        VBox info=new VBox(10,wrapped(t.name(),"tournament-name"));
        if(!selectedIsActive)info.getChildren().add(styled(state(t),"muted"));
        info.getChildren().addAll(new Separator(),field("Даты",dates(t)),field("Дата определения возраста",DATE.format(t.ageReferenceDate())));
        if(!t.location().isBlank()) info.getChildren().add(field("Место проведения",t.location()));
        if(!t.description().isBlank()) info.getChildren().add(field("Описание",t.description()));
        if(snapshot!=null && t.id().equals(snapshot.activeId())) {
            String names=String.join(", ",snapshot.disciplines().stream().filter(Discipline::enabled).map(Discipline::name).toList());
            info.getChildren().add(field("Дисциплины",names.isEmpty()?"Нет включённых":names));
        }
        ScrollPane scroll=new ScrollPane(info);scroll.setFitToWidth(true);scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinHeight(70);scroll.getStyleClass().add("tournament-detail-scroll");VBox.setVgrow(scroll,Priority.ALWAYS);
        open.setMaxWidth(Double.MAX_VALUE);
        for(Button b:List.of(settingsButton,edit,delete))b.setMaxWidth(Double.MAX_VALUE);
        if(selectedIsActive){
            // The active tournament cannot be deleted; close it first.
            HBox tools=new HBox(8,settingsButton,edit);HBox.setHgrow(settingsButton,Priority.ALWAYS);HBox.setHgrow(edit,Priority.ALWAYS);
            detail.getChildren().addAll(scroll,tools);
        }else detail.getChildren().addAll(scroll,open,delete);
        actions();
    }
    private void render(Snapshot data) {
        Tournament before=table.getSelectionModel().getSelectedItem(); UUID id=preferredSelection!=null?preferredSelection:before==null?data.activeId():before.id(); preferredSelection=null;
        if(snapshot!=null&&!Objects.equals(snapshot.activeId(),data.activeId()))fightOrders.clear();
        snapshot=data; fresh=true; connection.setText("Сервер доступен"); connection.getStyleClass().remove("muted"); if(!connection.getStyleClass().contains("startup-connected")) connection.getStyleClass().add("startup-connected");
        table.getItems().setAll(data.tournaments()); table.refresh();
        if(id!=null) data.tournaments().stream().filter(t -> t.id().equals(id)).findFirst().ifPresent(t -> table.getSelectionModel().select(t));
        if(table.getSelectionModel().isEmpty() && !table.getItems().isEmpty()) table.getSelectionModel().selectFirst();
        Tournament active=data.active(); activeName.setText(active==null?"Не открыты":active.name()); activeDates.setText(active==null?"Откройте существующие или создайте новые.":dates(active));
        renderDetail();
    }
    public void refresh(boolean manual) {
        if(disposed || busy || dialogOpen) return;
        if(accessPage!=null){accessPage.refreshIfIdle();return;}
        if(categoryPage!=null){if(manual)categoryPage.reload();else categoryPage.poll();return;}
        if(registryPage!=null){if(manual&&!registryPage.blocked())registryPage.reload();else registryPage.poll();return;}
        run(() -> api.tournaments(session),data -> {render(data); if(manual) notice("");},false);
    }
    private void create() {
        if(!fresh || busy) return;
        dialogOpen=true; Draft draft;
        try { draft=metadataDialog(null,true); } finally {dialogOpen=false;}
        if(draft==null) return;
        notice("Создание базы соревнований…");
        run(() -> api.createTournament(session,draft).thenCompose(t -> api.tournaments(session).thenApply(s -> new Change(t.id(),s))),
            change -> {preferredSelection=change.id(); render(change.data()); notice("Соревнования созданы. Нажмите «Открыть», чтобы начать работу.");},true);
    }
    private record Change(UUID id,Snapshot data) {}
    private void openSelected() {
        Tournament selected=table.getSelectionModel().getSelectedItem();
        if(!fresh || busy || selected==null || !selected.canOpen() || Objects.equals(selected.id(),snapshot.activeId())) return;
        if(snapshot.activeId()!=null && !confirm("Сменить соревнования?","Текущие соревнования будут закрыты, сеансы арбитров и главного судьи перестанут действовать. Убедитесь, что все бои завершены.","Открыть")) return;
        notice("Открытие соревнований…");
        run(() -> api.openTournament(session,selected.id()).thenCompose(t -> api.tournaments(session)),data -> {preferredSelection=selected.id();render(data); notice("");},true);
    }
    private void closeActive() {
        if(!fresh || busy || snapshot==null || snapshot.activeId()==null) return;
        if(!confirm("Закрыть соревнования?","Судейские сеансы перестанут действовать. Убедитесь, что все бои завершены. Данные останутся в базе, соревнования можно открыть снова.","Закрыть")) return;
        notice("Закрытие соревнований…");
        run(() -> api.closeTournament(session).thenCompose(v -> api.tournaments(session)),data -> {render(data);notice("");},true);
    }
    private void deleteSelected() {
        Tournament t=table.getSelectionModel().getSelectedItem();
        if(!fresh||busy||t==null||Objects.equals(t.id(),snapshot.activeId())||"CREATING".equals(t.databaseState()))return;
        if(!confirm("Удалить соревнования?",t.name()+"\nСоревнования переместятся в корзину. Данные и результаты можно восстановить.","Удалить"))return;
        notice("Удаление…");
        run(()->api.deleteTournament(session,t.id()).thenCompose(v->api.tournaments(session)),data->{render(data);notice("Соревнования перемещены в корзину.");},true);
    }
    private void showTrash() {
        if(!fresh||busy)return;
        run(()->api.trash(session),items->{
            dialogOpen=true;Tournament selected;
            try {
                Dialog<Tournament> dialog=new Dialog<>();StyledDialogs.style(dialog,this,dark.getAsBoolean());
                dialog.getDialogPane().setPrefWidth(620);
                TableView<Tournament> deleted=new TableView<>();
                TableColumn<Tournament,String> name=new TableColumn<>("Название"),date=new TableColumn<>("Даты");
                name.setCellValueFactory(c->new ReadOnlyStringWrapper(c.getValue().name()));date.setCellValueFactory(c->new ReadOnlyStringWrapper(dates(c.getValue())));
                name.setPrefWidth(330);date.setPrefWidth(180);deleted.getColumns().setAll(name,date);deleted.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
                deleted.setFixedCellSize(34);deleted.setPlaceholder(new Label("Корзина пуста"));deleted.getItems().setAll(items);deleted.setPrefHeight(300);
                dialog.getDialogPane().setContent(StyledDialogs.content("Корзина",deleted));
                ButtonType restore=new ButtonType("Восстановить",ButtonBar.ButtonData.OK_DONE),cancel=new ButtonType("Закрыть",ButtonBar.ButtonData.CANCEL_CLOSE);
                dialog.getDialogPane().getButtonTypes().setAll(cancel,restore);
                dialog.getDialogPane().lookupButton(restore).disableProperty().bind(deleted.getSelectionModel().selectedItemProperty().isNull());
                dialog.setResultConverter(b->b==restore?deleted.getSelectionModel().getSelectedItem():null);
                selected=dialog.showAndWait().orElse(null);
            }finally{dialogOpen=false;}
            if(selected!=null)run(()->api.restoreTournament(session,selected.id()).thenCompose(t->api.tournaments(session)),data->{preferredSelection=selected.id();render(data);notice("Соревнования восстановлены.");},true);
        },false);
    }
    private Tournament selectedActive() {
        Tournament t=table.getSelectionModel().getSelectedItem();
        return fresh&&!busy&&snapshot!=null&&t!=null&&t.id().equals(snapshot.activeId())&&"ACTIVE".equals(t.status())?t:null;
    }
    private void configureSelected(){
        Tournament t=selectedActive();if(t==null)return;
        run(()->api.configuration(session,t.id()),config->{
            dialogOpen=true; ConfigurationInput input;
            try{input=TournamentConfigurationDialog.show(this,dark.getAsBoolean(),config);}finally{dialogOpen=false;}
            if(input!=null)run(()->api.saveConfiguration(session,t.id(),input).thenCompose(v->api.tournaments(session)),
                    data->{render(data);notice("Настройки сохранены.");},true);
        },false);
    }
    private void editSelected(){
        Tournament t=selectedActive();if(t==null)return;
        run(()->api.configuration(session,t.id()),config->{
            dialogOpen=true;Draft input;
            try{input=metadataDialog(t,config.ageReferenceEditable());}finally{dialogOpen=false;}
            if(input!=null)run(()->api.updateTournament(session,t.id(),input).thenCompose(v->api.tournaments(session)),
                    data->{render(data);notice("Сведения сохранены.");},true);
        },false);
    }
    private void showTournaments(){
        if(busy||dialogOpen||(accessPage!=null&&accessPage.blocked()))return;
        if(!leaveRegistry()||!leaveCategory())return;
        if(accessPage!=null){accessPage.dispose();accessPage=null;}
        setCenter(tournamentPage);accessButton.getStyleClass().remove("nav-selected");
        if(!tournamentNav.getStyleClass().contains("nav-selected"))tournamentNav.getStyleClass().add("nav-selected");
        refresh(false);
    }
    private boolean leaveRegistry(){
        if(registryPage==null)return true;
        if(!registryPage.canLeave())return false;
        registryPage.dispose();registryPage=null;registryNav.getStyleClass().remove("nav-selected");return true;
    }
    private void showRegistry(){
        if(busy||dialogOpen||registryPage!=null||(accessPage!=null&&accessPage.blocked()))return;
        Tournament t=snapshot==null?null:snapshot.active();
        if(!fresh||t==null||!"ACTIVE".equals(t.status()))return;
        if(!leaveCategory())return;
        if(accessPage!=null){accessPage.dispose();accessPage=null;}
        registryPage=new RegistryPage(new RegistryClient(api,session,t.id()),t.name(),dark,value->{
            busy=value;mutationInProgress=value&&registryPage!=null&&registryPage.hasPendingMutation();busyChanged.accept(value);actions();
        },expired);
        setCenter(registryPage);tournamentNav.getStyleClass().remove("nav-selected");accessButton.getStyleClass().remove("nav-selected");
        registryNav.getStyleClass().add("nav-selected");registryPage.reload();
    }
    private boolean leaveCategory(){
        if(categoryPage==null)return true;
        if(!categoryPage.canLeave())return false;
        categoryPage.dispose();categoryPage=null;setLeft(workspaceSidebar);categoryNav.getStyleClass().remove("nav-selected");totalNav.getStyleClass().remove("nav-selected");bracketsNav.getStyleClass().remove("nav-selected");distributionNav.getStyleClass().remove("nav-selected");diplomasNav.getStyleClass().remove("nav-selected");return true;
    }
    private void showCategory(boolean total){
        if(busy||dialogOpen||(accessPage!=null&&accessPage.blocked()))return;
        if(total&&categoryPage instanceof TotalPage||!total&&categoryPage instanceof CategoryRulesPage)return;
        Tournament t=snapshot==null?null:snapshot.active();
        if(!fresh||t==null||!"ACTIVE".equals(t.status()))return;
        if(!leaveRegistry()||!leaveCategory())return;
        if(accessPage!=null){accessPage.dispose();accessPage=null;}
        var client=new CategoryClient(api,session,t.id());
        Consumer<Boolean> change=value->{busy=value;mutationInProgress=value&&categoryPage!=null&&categoryPage.hasPendingMutation();busyChanged.accept(value);actions();};
        categoryPage=total?new TotalPage(client,dark,change,expired):new CategoryRulesPage(client,dark,change,expired);
        setCenter(categoryPage);tournamentNav.getStyleClass().remove("nav-selected");accessButton.getStyleClass().remove("nav-selected");
        (total?totalNav:categoryNav).getStyleClass().add("nav-selected");categoryPage.reload();
    }
    private void showWorkflow(Button nav,UUID bracket){
        if(busy||dialogOpen||(accessPage!=null&&accessPage.blocked()))return;
        Tournament t=snapshot==null?null:snapshot.active();if(!fresh||t==null||!"ACTIVE".equals(t.status()))return;
        if(!leaveRegistry()||!leaveCategory())return;
        if(accessPage!=null){accessPage.dispose();accessPage=null;}
        var client=new CategoryClient(api,session,t.id());
        Consumer<Boolean> change=value->{busy=value;mutationInProgress=value&&categoryPage!=null&&categoryPage.hasPendingMutation();busyChanged.accept(value);actions();};
        categoryPage=nav==diplomasNav?new ru.cus.client.ui.registry.DiplomaPage(client,dark,change,expired,t.id(),t.name(),t.startDate()):
                nav==distributionNav?new DistributionPage(client,dark,change,expired,id->{if(categoryPage instanceof DistributionPage board)distributionState=board.viewState();showWorkflow(bracketsNav,id);}):new BracketsPage(client,dark,change,expired,false,bracket,null);
        if(categoryPage instanceof DistributionPage board){
            board.onMat(mat->{distributionState=board.viewState();showMat(UUID.fromString(mat.path("id").asText()),mat.path("name").asText());});
            if(distributionState!=null){board.restore(distributionState);distributionState=null;}
        }
        if(categoryPage instanceof BracketsPage bp){setLeft(workspaceSidebar);
            bp.enableDiplomas(t.name(),t.startDate());
            bp.onFight(payload->{var h=payload.path("detail").path("bracket");UUID mat=UUID.fromString(h.path("matId").asText());showMat(mat,payload.path("matName").asText("Доянг"),payload);});
        }
        setCenter(categoryPage);tournamentNav.getStyleClass().remove("nav-selected");accessButton.getStyleClass().remove("nav-selected");nav.getStyleClass().add("nav-selected");categoryPage.reload();
    }
    private void showMat(UUID mat,String name){showMat(mat,name,null);}
    private void showMat(UUID mat,String name,com.fasterxml.jackson.databind.JsonNode fight){
        if(busy||dialogOpen)return;Tournament t=snapshot==null?null:snapshot.active();if(t==null||!fresh||!leaveRegistry()||!leaveCategory())return;
        if(accessPage!=null){accessPage.dispose();accessPage=null;}
        var client=new CategoryClient(api,session,t.id());
        Consumer<Boolean> change=value->{busy=value;mutationInProgress=value&&categoryPage!=null&&categoryPage.hasPendingMutation();busyChanged.accept(value);actions();};
        categoryPage=new MatWorkspace(client,dark,change,expired,mat,name,"К распределению",()->showWorkflow(distributionNav,null),fightOrders.computeIfAbsent(mat,k->new LocalFightOrder()));
        if(fight!=null)((MatWorkspace)categoryPage).openAfterReload(fight);
        setLeft(null);setCenter(categoryPage);distributionNav.getStyleClass().add("nav-selected");categoryPage.reload();
    }
    private void configureAccess(){
        Tournament t=snapshot==null?null:snapshot.active();
        if(!fresh||busy||t==null||!"ACTIVE".equals(t.status())||accessPage!=null)return;
        if(!leaveRegistry()||!leaveCategory())return;
        setCenter(tournamentPage);
        if(!tournamentNav.getStyleClass().contains("nav-selected"))tournamentNav.getStyleClass().add("nav-selected");
        run(()->api.access(session,t.id()),data->{
            accessPage=new AccessManagementDialog(dark,api,session,t.id(),data,value->{
                busy=value;mutationInProgress=value;busyChanged.accept(value);actions();
            },expired);
            setCenter(accessPage);tournamentNav.getStyleClass().remove("nav-selected");
            if(!accessButton.getStyleClass().contains("nav-selected"))accessButton.getStyleClass().add("nav-selected");
        },false);
    }
    private boolean confirm(String title,String message,String action) {
        dialogOpen=true; try {return StyledDialogs.confirm(this,dark.getAsBoolean(),title,message,action);} finally {dialogOpen=false;}
    }
    private Draft metadataDialog(Tournament existing,boolean ageEditable) {
        Dialog<Draft> dialog=new Dialog<>(); StyledDialogs.style(dialog,this,dark.getAsBoolean()); String title=existing==null?"Новые соревнования":"Изменить соревнования"; dialog.setTitle(title);
        TextField name=new TextField(), location=new TextField(); name.setPromptText("Название"); location.setPromptText("Место проведения (необязательно)");
        name.setAccessibleText("Название соревнований"); location.setAccessibleText("Место проведения");
        DatePicker start=new DatePicker(LocalDate.now()), end=new DatePicker(), age=new DatePicker();
        for(DatePicker picker:List.of(start,end,age)) {picker.setEditable(false); picker.setMaxWidth(Double.MAX_VALUE);}
        end.setPromptText("Как дата начала"); age.setPromptText("Как дата начала");
        GridPane grid=new GridPane(); grid.setHgap(12); grid.setVgap(9);
        Label startLabel=styled("Начало","muted"), endLabel=styled("Окончание","muted"), ageLabel=styled("Возраст на дату","muted");
        startLabel.setLabelFor(start); endLabel.setLabelFor(end); ageLabel.setLabelFor(age);
        grid.addRow(0,startLabel,start); grid.addRow(1,endLabel,end); grid.addRow(2,ageLabel,age);
        GridPane.setHgrow(start,Priority.ALWAYS); GridPane.setHgrow(end,Priority.ALWAYS); GridPane.setHgrow(age,Priority.ALWAYS);
        TextArea description=new TextArea(); description.setPromptText("Описание (необязательно)"); description.setAccessibleText("Описание"); description.setPrefRowCount(2); description.setWrapText(true);
        ComboBox<Tournament> source=new ComboBox<>(); source.setMaxWidth(Double.MAX_VALUE); source.setPromptText("Не копировать");
        source.getItems().setAll(snapshot.tournaments().stream().filter(Tournament::canOpen).toList());
        source.setConverter(new StringConverter<>() {public String toString(Tournament t){return t==null?"Не копировать":t.name()+" · "+DATE.format(t.startDate());} public Tournament fromString(String s){return null;}});
        Button reset=button("Сбросить",false); reset.setOnAction(e -> source.getSelectionModel().clearSelection()); HBox copy=new HBox(8,source,reset); HBox.setHgrow(source,Priority.ALWAYS);
        Label error=wrapped("","startup-error"); error.setVisible(false);error.setManaged(false);
        if(existing!=null){
            name.setText(existing.name());location.setText(existing.location());description.setText(existing.description());
            start.setValue(existing.startDate());end.setValue(existing.endDate());age.setValue(existing.ageReferenceDate());age.setDisable(!ageEditable);
        }
        VBox form=StyledDialogs.content(title,name,grid,location,description);
        if(existing==null)form.getChildren().addAll(styled("Копировать настройки из","muted"),copy);
        else if(!ageEditable)form.getChildren().add(wrapped("Дата определения возраста зафиксирована: участники уже зарегистрированы.","muted"));
        form.getChildren().add(error);
        dialog.getDialogPane().setContent(form); dialog.getDialogPane().setPrefWidth(520);
        ButtonType ok=new ButtonType(existing==null?"Создать":"Сохранить",ButtonBar.ButtonData.OK_DONE), cancel=new ButtonType("Отмена",ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(cancel,ok); Draft[] result={null};
        Button submit=(Button)dialog.getDialogPane().lookupButton(ok); submit.getStyleClass().add("primary-button");
        submit.addEventFilter(javafx.event.ActionEvent.ACTION,e -> {try {result[0]=new Draft(name.getText(),start.getValue(),end.getValue(),age.getValue(),location.getText(),description.getText(),source.getValue()==null?null:source.getValue().id());} catch(IllegalArgumentException ex){error.setText(ex.getMessage());error.setManaged(true);error.setVisible(true);e.consume();}});
        dialog.setResultConverter(b -> b==ok?result[0]:null); dialog.setOnShown(e -> name.requestFocus()); return dialog.showAndWait().orElse(null);
    }
    private <T> void run(Supplier<CompletableFuture<T>> task,Consumer<T> success,boolean mutation) {
        if(disposed || busy) return; busy=true; mutationInProgress=mutation; busyChanged.accept(true); actions();
        CompletableFuture<T> future;
        try { future=task.get(); } catch(RuntimeException ex) { future=CompletableFuture.failedFuture(ex); }
        future.whenComplete((value,error) -> Platform.runLater(() -> {
            if(disposed) return;
            busy=false;mutationInProgress=false;busyChanged.accept(false);
            if(error==null) success.accept(value);
            else {
                Throwable cause=AuthClient.unwrap(error);
                if(cause instanceof AuthClient.Failure f && f.status()==401) {expired.run();return;}
                fresh=false;connection.setText("Связь или данные не подтверждены"); connection.getStyleClass().remove("startup-connected"); if(!connection.getStyleClass().contains("muted")) connection.getStyleClass().add("muted");
                String text=cause instanceof AuthClient.Failure?cause.getMessage():"Не удалось загрузить данные.";
                notice(text+(mutation?" Обновите список перед повторным действием: операция могла выполниться.":""));
            }
            if(!disposed)actions();
        }));
    }
    public void dispose() {disposed=true;fightOrders.clear();if(accessPage!=null)accessPage.dispose();if(registryPage!=null)registryPage.dispose();if(categoryPage!=null)categoryPage.dispose();}
    public boolean canClose(){return categoryPage==null||categoryPage.canLeave();}
    public boolean hasPendingMutation(){return mutationInProgress;}
    private void actions() {
        Tournament selected=table.getSelectionModel().getSelectedItem();
        create.setDisable(busy || !fresh); close.setDisable(busy || !fresh || snapshot==null || snapshot.activeId()==null);
        boolean active=selected!=null && snapshot!=null && selected.id().equals(snapshot.activeId());
        open.setText(active?"Уже открыты":"Открыть");
        open.setDisable(busy || !fresh || selected==null || !selected.canOpen() || active);
        refresh.setDisable(busy); exit.setDisable(busy);
        trash.setDisable(busy||!fresh);
        delete.setDisable(busy||!fresh||selected==null||active||"CREATING".equals(selected.databaseState()));
        boolean editable=active&&"ACTIVE".equals(selected.status());
        edit.setDisable(busy||!fresh||!editable);settingsButton.setDisable(busy||!fresh||!editable);
        tournamentNav.setDisable(busy);
        accessButton.setDisable(busy||!fresh||snapshot==null||snapshot.active()==null||!"ACTIVE".equals(snapshot.active().status()));
        registryNav.setDisable(accessButton.isDisable());categoryNav.setDisable(accessButton.isDisable());totalNav.setDisable(accessButton.isDisable());bracketsNav.setDisable(accessButton.isDisable());distributionNav.setDisable(accessButton.isDisable());diplomasNav.setDisable(accessButton.isDisable());
    }
    public void showNotice(String text){notice(text);}
    private void notice(String text) {message.setText(text); message.setVisible(!text.isBlank());message.setManaged(!text.isBlank());}
    private static String dates(Tournament t) {return DATE.format(t.startDate())+(t.startDate().equals(t.endDate())?"":" — "+DATE.format(t.endDate()));}
    private static Label styled(String text,String style) {Label l=new Label(text);l.getStyleClass().add(style);return l;}
    private static Label wrapped(String text,String style) {Label l=styled(text,style);l.setWrapText(true);l.setMinHeight(Region.USE_PREF_SIZE);l.setMaxWidth(Double.MAX_VALUE);return l;}
    private static VBox field(String name,String value) {return new VBox(4,styled(name,"muted"),wrapped(value,"tournament-value"));}
    private static Button button(String text,boolean primary) {Button b=new Button(text);b.getStyleClass().addAll(primary?"primary-button":"quiet-button","tournament-action");return b;}
}
