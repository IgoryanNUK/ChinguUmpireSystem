package ru.cus.client.ui.startup;

import javafx.application.Platform;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import javafx.util.Duration;
import javafx.geometry.Insets;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.SVGPath;
import ru.cus.client.api.ServerHealthClient;
import ru.cus.client.api.AuthClient;
import ru.cus.client.api.SessionStore;
import ru.cus.client.api.DiscoveryClient;
import ru.cus.client.server.LocalServerManager;
import ru.cus.client.config.ClientSettings;
import ru.cus.client.config.InstallationMode;
import ru.cus.client.config.ServerAddress;
import ru.cus.client.ui.tournaments.StyledDialogs;
import ru.cus.client.ui.BrandAssets;
import ru.cus.client.ui.tournaments.TournamentWorkspace;
import ru.cus.client.ui.registry.OfficialsWorkspace;

import java.util.prefs.BackingStoreException;
import java.util.List;
import java.util.Optional;
import java.nio.file.Files;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Startup, discovery, local process lifecycle and authenticated session entry. */
public final class StartupController {
    private enum Page { HOME, PASSWORD, CODE, SERVER, SETTINGS, WORKSPACE }

    @FXML private BorderPane root;
    @FXML private VBox body;
    @FXML private Button serverButton, settingsButton, themeButton;
    private ClientSettings settings;
    private InstallationMode installation;
    private Page page = Page.HOME;
    private Page settingsReturn = Page.HOME;
    private Page serverReturn = Page.HOME;
    private final ServerHealthClient health = new ServerHealthClient();
    private final DiscoveryClient discoveryClient = new DiscoveryClient(health);
    private final AuthClient auth = new AuthClient();
    private final SessionStore sessions = new SessionStore();
    private SessionStore.Saved savedSession;
    private final LocalServerManager local = new LocalServerManager(health);
    private AuthClient.Workspace workspace;
    private Node startupCenter;
    private StackPane centerLayer,loadingOverlay;
    private ProgressIndicator loadingIndicator;
    private BrandAssets startupBrand;
    private TournamentWorkspace tournaments;
    private OfficialsWorkspace officials;
    private double startupWidth, startupHeight;
    private boolean busy;
    private int displayedLocalPort;
    private final Timeline sessionPoll = new Timeline(new KeyFrame(Duration.seconds(5), e -> refreshSession()));
    private long revision;
    private final javafx.animation.PauseTransition sessionRetry=new javafx.animation.PauseTransition(Duration.seconds(5));
    private CompletableFuture<ServerHealthClient.Result> pending;
    private boolean available;

    private Label notice, sessionStatus;

    public void configure(InstallationMode installation, ClientSettings settings) {
        this.installation = installation;
        this.settings = settings;
        startupCenter=root.getCenter();
        root.setCenter(null);
        centerLayer=new StackPane();
        loadingIndicator=new ProgressIndicator(ProgressIndicator.INDETERMINATE_PROGRESS);
        loadingIndicator.setMaxSize(42,42);loadingIndicator.setPrefSize(42,42);
        loadingIndicator.setAccessibleText("Выполняется операция");
        StackPane loadingBox=new StackPane(loadingIndicator);loadingBox.getStyleClass().add("loading-box");
        loadingBox.setMaxSize(76,76);loadingBox.setPrefSize(76,76);
        loadingOverlay=new StackPane(loadingBox);loadingOverlay.getStyleClass().add("loading-overlay");
        loadingOverlay.setPickOnBounds(true);loadingOverlay.setCursor(javafx.scene.Cursor.WAIT);
        loadingOverlay.setVisible(false);loadingOverlay.setManaged(false);
        centerLayer.getChildren().setAll(startupCenter,loadingOverlay);root.setCenter(centerLayer);
        serverButton.setVisible(installation.supportsLocalServer());
        serverButton.setManaged(installation.supportsLocalServer());
        serverButton.setGraphic(icon("M3 4 H21 V10 H3 Z M3 14 H21 V20 H3 Z M7 7 H8 M7 17 H8"));
        settingsButton.setGraphic(icon("M12 8 A4 4 0 1 0 12 16 A4 4 0 1 0 12 8 M12 2 V5 M12 19 V22 M2 12 H5 M19 12 H22 M5 5 L7 7 M17 17 L19 19 M5 19 L7 17 M17 7 L19 5"));
        applyTheme();
        sessionPoll.setCycleCount(Timeline.INDEFINITE);
        sessionRetry.setOnFinished(e->resumeSession());
        show(Page.HOME);
        Platform.runLater(()->{
            if(root.getScene()!=null&&root.getScene().getWindow() instanceof Stage stage)BrandAssets.installIcon(stage);
            loadSession();
        });
    }

    private void show(Page next) {
        invalidateCheck();sessionRetry.stop();
        if((tournaments!=null||officials!=null) && next!=Page.WORKSPACE) {
            if(tournaments!=null)tournaments.dispose(); tournaments=null; if(officials!=null)officials.dispose();officials=null;setCenterContent(startupCenter);
            if(root.getScene()!=null && root.getScene().getWindow() instanceof Stage stage) {
                stage.setMinWidth(560); stage.setMinHeight(480);
                if(!stage.isMaximized()) { stage.setWidth(startupWidth); stage.setHeight(startupHeight); }
            }
        }
        boolean secretary=next==Page.WORKSPACE && workspace!=null;
        serverButton.setVisible(!secretary && installation.supportsLocalServer()); serverButton.setManaged(serverButton.isVisible());
        settingsButton.setVisible(!secretary); settingsButton.setManaged(!secretary);
        page = next;
        body.setMaxWidth(next==Page.HOME?435:360);
        body.getChildren().clear();
        notice = label("", "startup-error");
        notice.setWrapText(true);
        notice.setVisible(false);
        notice.setManaged(false);
        settingsButton.setDisable(next == Page.SETTINGS || next == Page.WORKSPACE);
        serverButton.setDisable(next == Page.SERVER || next == Page.SETTINGS || next == Page.WORKSPACE);
        switch (next) {
            case HOME -> home();
            case PASSWORD -> login(false);
            case CODE -> login(true);
            case SERVER -> server();
            case SETTINGS -> connectionSettings();
            case WORKSPACE -> authenticatedWorkspace();
        }
        body.getChildren().add(notice);
    }

    private void home() {
        startupBrand=new BrandAssets(false,settings.dark());
        VBox brand=startupBrand;
        brand.setAlignment(Pos.CENTER);
        brand.setMaxWidth(Double.MAX_VALUE);
        VBox.setMargin(brand, new javafx.geometry.Insets(0, 0, 32, 0));
        body.getChildren().addAll(brand,
                choice("Войти как секретарь", "M5 4 H19 V21 H5 Z M9 4 V2 H15 V4 M8 10 H16 M8 14 H16 M8 18 H13", () -> {
                    show(Page.PASSWORD);
                }),
                choice("Войти по коду", "M14 4 A5 5 0 1 1 10 12 L3 19 V22 H6 L8 20 V17 H11 L14 14", () -> {
                    show(Page.CODE);
                }));
        if(savedSession!=null&&savedSession.address().equals(settings.endpoint(installation)))sessionRetry.playFromStart();
    }

    private void login(boolean code) {
        heading(code ? "Вход по коду" : "Вход секретаря", Page.HOME);
        TextField input = code ? new TextField() : new PasswordField();
        input.setPromptText(code ? "000000" : "Пароль");
        input.setAccessibleText(code ? "Шестизначный код доступа" : "Пароль секретаря");
        input.getStyleClass().add(code ? "startup-code" : "startup-password");
        input.setTextFormatter(new TextFormatter<String>(change -> code
                ? (change.getControlNewText().matches("[0-9]{0,6}") ? change : null)
                : (change.getControlNewText().length() <= 1024 ? change : null)));
        ServerAddress address = settings.endpoint(installation);
        Button login = primary("Войти", () -> {
            if (!available || busy) return;
            if (!isLoopback(address) && !confirm("Подключение без шифрования", "Адрес: " + address.display() + "\n\nПароль или код и сеанс передаются по HTTP без шифрования. При следующем запуске клиент автоматически подключится к этому адресу с сохранённым сеансом. Продолжайте только в доверенной сети и если это ваш сервер.", "Продолжить")) return;
            String credential = input.getText();
            input.clear();
            submitLogin(address, code, credential, false);
        });
        login.setDefaultButton(true);
        Runnable updateLogin = () -> login.setDisable(!available || busy ||
                (code ? input.getText().length() != 6 : input.getText().isBlank()));
        input.textProperty().addListener((obs, old, value) -> updateLogin.run());
        body.getChildren().addAll(input, login, new Separator());
        Label status = label("", "muted"); status.setWrapText(true); status.setMaxWidth(Double.MAX_VALUE);
        VBox connection = new VBox(3, status);
        HBox.setHgrow(connection, Priority.ALWAYS);
        Button retry = quiet("Повторить", () -> {});
        retry.setVisible(false); retry.setManaged(false);
        HBox row = new HBox(6, connection, retry, quiet("Изменить", this::openSettings));
        row.setAlignment(Pos.CENTER_LEFT);
        VBox results = new VBox(7);
        results.setVisible(false); results.setManaged(false);
        body.getChildren().addAll(row, results);
        Button search = quiet("Найти сервер", () -> searchServers(results, status, address));
        search.setVisible(false); search.setManaged(false);
        body.getChildren().add(search);
        Runnable check = () -> {
            available = false; updateLogin.run();
            retry.setVisible(false); retry.setManaged(false);
            search.setVisible(false); search.setManaged(false);
            results.getChildren().clear(); results.setVisible(false); results.setManaged(false);
            status.setText(address.configured() ? "Подключение…" : "Адрес не задан");
            status.getStyleClass().remove("startup-connected");
            probe(address, result -> {
                available = result.available(); updateLogin.run();
                status.setText(statusText(result));
                status.setTooltip(new Tooltip(result.detail()));
                if (available) {
                    status.getStyleClass().add("startup-connected"); remember(address);
                } else {
                    retry.setVisible(address.configured()); retry.setManaged(address.configured());
                    search.setVisible(true); search.setManaged(true);
                    if (settings.discovery()) searchServers(results, status, address);
                }
            });
        };
        retry.setOnAction(event -> check.run());
        check.run();
        long current = revision;
        Platform.runLater(() -> { if (revision == current) input.requestFocus(); });
    }

    private void searchServers(VBox results, Label status, ServerAddress old) {
        invalidateCheck(); long current = revision;
        status.setText("Поиск сервера…");
        results.getChildren().clear(); results.setVisible(true); results.setManaged(true);
        discoveryClient.search().whenComplete((found,error) -> Platform.runLater(() -> {
            if (current != revision) return;
            if (error != null || found.isEmpty()) {
                status.setText(old.configured() ? "Сервер недоступен" : "Сервер не найден");
                results.getChildren().setAll(label("Проверьте сеть или укажите адрес вручную.", "muted"));
                return;
            }
            status.setText(found.size() == 1 ? "Сервер найден" : "Выберите сервер");
            for (ServerAddress address : found) {
                Button select = quiet(address.display() + "  →", () -> useEndpoint(address));
                select.getStyleClass().add("startup-check"); select.setMaxWidth(Double.MAX_VALUE);
                results.getChildren().add(select);
            }
        }));
    }

    private void useEndpoint(ServerAddress address) {
        try { if(!address.equals(settings.endpoint(installation)) && !forgetSaved())return; settings.saveConnection(address, settings.discovery()); show(page); }
        catch (BackingStoreException | SecurityException ex) { inform("Не удалось сохранить адрес."); }
    }

    private static boolean isLoopback(ServerAddress address) {
        return address.host().equals("127.0.0.1") || address.host().equals("::1") || address.host().equalsIgnoreCase("localhost");
    }

    private void submitLogin(ServerAddress address, boolean code, String credential, boolean replace) {
        setBusy(true); inform("Вход…");
        auth.login(address, code, credential, replace).whenComplete((result,error) -> Platform.runLater(() -> {
            setBusy(false);
            if (error != null) {
                Throwable cause = AuthClient.unwrap(error);
                if (!replace && code && cause instanceof AuthClient.Failure f && f.replaceAllowed()
                        && confirm("Сеанс уже открыт", f.getMessage(), "Заменить сеанс")) {
                    submitLogin(address, true, credential, true); return;
                }
                inform(cause instanceof AuthClient.Failure ? cause.getMessage() : "Не удалось выполнить вход.");
                return;
            }
            enterWorkspace(result);
        }));
    }

    private void loadSession() {
        if(page!=Page.HOME||busy) return;
        try {
            savedSession=sessions.load().orElse(null);
            if(savedSession!=null && !savedSession.address().equals(settings.endpoint(installation))) {
                forgetSaved(); return;
            }
            if(savedSession!=null)resumeSession();
        }catch(java.io.IOException|SecurityException ex){inform("Не удалось прочитать сохранённый сеанс. Войдите заново.");}
    }

    private void resumeSession() {
        if(savedSession==null||page!=Page.HOME)return;
        if(busy){sessionRetry.playFromStart();return;}
        if(!savedSession.address().equals(settings.endpoint(installation)))return;
        setBusy(true);inform("Подключение…");
        auth.resume(savedSession,settings.endpoint(installation)).whenComplete((result,error)->Platform.runLater(()->{
            setBusy(false);
            if(error==null){enterWorkspace(result);return;}
            Throwable cause=AuthClient.unwrap(error);
            if(cause instanceof AuthClient.Failure f && f.status()==401){
                forgetSaved();show(Page.HOME);inform("Сеанс завершён. Войдите повторно.");
            }else{
                show(Page.HOME);inform("Сервер недоступен. Повторное подключение…");sessionRetry.playFromStart();
            }
        }));
    }

    private void enterWorkspace(AuthClient.Workspace result) {
        workspace=result;savedSession=null;
        String warning=null;
        if(sessions.supported()){
            try{sessions.save(result);}catch(java.io.IOException|SecurityException ex){
                forgetSaved();warning="Не удалось безопасно сохранить сеанс. При следующем запуске может потребоваться вход.";
            }
        }
        sessionPoll.playFromStart();show(Page.WORKSPACE);
        if(warning!=null){
            if(tournaments!=null)tournaments.showNotice(warning);else inform(warning);
        }
    }

    private boolean forgetSaved(){
        savedSession=null;
        try{sessions.clear();return true;}
        catch(java.io.IOException|SecurityException ex){inform("Не удалось удалить локальный сеанс. Проверьте доступ к папке приложения.");return false;}
    }

    private void authenticatedWorkspace() {
        if(workspace.identity().role()==AuthClient.Role.SECRETARY) {
            if(tournaments==null) {
                tournaments=new TournamentWorkspace(auth,workspace.session(),settings::dark,this::setBusy,() -> {
                    clearSession(); inform("Сеанс завершён. Войдите повторно.");
                },() -> logout(null));
                setCenterContent(tournaments);
                if(root.getScene()!=null && root.getScene().getWindow() instanceof Stage stage) {
                    startupWidth=stage.getWidth(); startupHeight=stage.getHeight();
                    stage.setMinWidth(980); stage.setMinHeight(650);
                    if(!stage.isMaximized()) {stage.setWidth(Math.max(1180,startupWidth));stage.setHeight(Math.max(720,startupHeight));stage.centerOnScreen();}
                }
                tournaments.refresh(true);
            }
            return;
        }
        if(officials==null){
            officials=new OfficialsWorkspace(auth,workspace,settings::dark,this::setBusy,()->{clearSession();inform("Сеанс завершён. Войдите повторно.");},()->logout(null));
            setCenterContent(officials);
            if(root.getScene()!=null&&root.getScene().getWindow() instanceof Stage stage){startupWidth=stage.getWidth();startupHeight=stage.getHeight();stage.setMinWidth(980);stage.setMinHeight(650);if(!stage.isMaximized()){stage.setWidth(Math.max(1180,startupWidth));stage.setHeight(Math.max(720,startupHeight));stage.centerOnScreen();}}
        }
    }

    private void refreshSession() {
        if (workspace == null || busy || page != Page.WORKSPACE) return;
        if(tournaments!=null) { tournaments.refresh(false); return; }
        if(officials!=null){officials.poll();return;}
        AuthClient.Session session = workspace.session();
        long current = revision;
        auth.workspace(session).whenComplete((result,error) -> Platform.runLater(() -> {
            if (current != revision || workspace == null || workspace.session() != session || busy) return;
            if (error == null) { workspace=result; show(Page.WORKSPACE); return; }
            Throwable cause=AuthClient.unwrap(error);
            if (cause instanceof AuthClient.Failure f && f.status()==401) {
                clearSession(); inform("Сеанс завершён. Войдите повторно.");
            } else {
                sessionStatus.setText("Связь не подтверждена");
                sessionStatus.getStyleClass().remove("startup-connected");
                sessionStatus.getStyleClass().add("startup-error");
                inform(cause instanceof AuthClient.Failure ? cause.getMessage() : "Проверьте подключение.");
            }
        }));
    }

    private void clearSession() { workspace=null; sessionPoll.stop(); show(Page.HOME); forgetSaved(); }

    private void logout(Stage ignored) {
        if (busy || workspace==null) return;
        // An explicit exit always forgets the local credential, even without network.
        if(!forgetSaved()){
            if(tournaments!=null)tournaments.showNotice("Не удалось удалить сохранённый сеанс. Проверьте доступ к папке приложения.");
            return;
        }
        setBusy(true); if(tournaments!=null)tournaments.setDisable(true);
        auth.logout(workspace.session()).whenComplete((result,error) -> Platform.runLater(() -> {
            setBusy(false);
            if(tournaments!=null)tournaments.setDisable(false);
            clearSession();
            if(error!=null)inform("Локальный сеанс удалён, но сервер не подтвердил выход. При новом входе может потребоваться замена сеанса.");
        }));
    }

    public void onClose(WindowEvent event, Stage stage) {
        if (busy && (tournaments==null || tournaments.hasPendingMutation() || tournaments.isDisable())) {
            event.consume(); if(tournaments==null) inform("Дождитесь завершения операции.");
            else tournaments.showNotice("Дождитесь завершения операции."); return;
        }
        if(officials!=null&&!officials.canLeave()||tournaments!=null&&!tournaments.canClose()){event.consume();return;}
        // Closing the window is not logout. The server token keeps its original expiry.
        sessionPoll.stop(); sessionRetry.stop(); invalidateCheck();
        if(tournaments!=null)tournaments.dispose();if(officials!=null)officials.dispose();
    }

    private void setCenterContent(Node node){
        centerLayer.getChildren().setAll(node,loadingOverlay);
    }

    private void setBusy(boolean value) {
        busy=value; body.setDisable(value);
        if(loadingOverlay!=null){
            loadingOverlay.setManaged(value);loadingOverlay.setVisible(value);
            // Hiding the indicator stops the indefinite animation when work finishes.
            loadingIndicator.setProgress(value?ProgressIndicator.INDETERMINATE_PROGRESS:0);
        }
        settingsButton.setDisable(value || page==Page.SETTINGS || page==Page.WORKSPACE);
        serverButton.setDisable(value || page==Page.SETTINGS || page==Page.SERVER || page==Page.WORKSPACE);
    }

    private boolean confirm(String title, String text, String action) {
        return StyledDialogs.confirm(root,settings.dark(),title,text,action);
    }

    private void styleDialog(Dialog<?> dialog) {
        StyledDialogs.style(dialog,root,settings.dark());
    }

    private static String statusText(ServerHealthClient.Result result) {
        return switch (result.state()) {
            case AVAILABLE -> "Сервер доступен";
            case NOT_CONFIGURED -> "Адрес не задан";
            case UNREACHABLE -> "Сервер недоступен";
            case INVALID_RESPONSE -> "Некорректный ответ";
        };
    }

    private void invalidateCheck() {
        revision++;
        available = false;
        if (pending != null) pending.cancel(true);
        pending = null;
    }

    private void probe(ServerAddress address, Consumer<ServerHealthClient.Result> onResult) {
        invalidateCheck();
        long current = revision;
        pending = health.check(address);
        pending.whenComplete((result, error) -> Platform.runLater(() -> {
            if (current != revision) return;
            pending = null;
            onResult.accept(error == null ? result : new ServerHealthClient.Result(
                    ServerHealthClient.State.UNREACHABLE, "Не удалось проверить подключение."));
        }));
    }

    private void remember(ServerAddress address) {
        try { settings.rememberSuccessful(address); }
        catch (BackingStoreException | SecurityException ex) { inform("Не удалось запомнить успешное подключение."); }
    }

    private void server() {
        heading("Управление сервером", serverReturn);
        Label state=label("Проверка…", "section-title");
        Label detail=label("", "muted"); detail.setWrapText(true);
        VBox panel=new VBox(9,state,detail); panel.getStyleClass().add("panel");
        VBox addresses=new VBox(5); panel.getChildren().add(addresses);
        Button start=primary("Запустить", () -> configureProcess(false));
        Button stop=quiet("Остановить", () -> {
            if (confirm("Остановка сервера", "Все подключённые клиенты потеряют связь. Перед остановкой убедитесь, что бои завершены и результаты отправлены.", "Остановить"))
                processOperation(local::stop);
        });
        Button restart=quiet("Перезапустить", () -> configureProcess(true));
        Button use=quiet("Подключиться к локальному", () -> {});
        Button refresh=quiet("Обновить", () -> show(Page.SERVER));
        Button logs=quiet("Журнал", this::showLogs);
        HBox actions=new HBox(8,stop,restart); HBox tools=new HBox(8,refresh,logs);
        body.getChildren().addAll(panel,start,actions,use,tools);
        for (Button b : List.of(start,stop,restart,use)) b.setDisable(true);
        long current=revision;
        local.status().whenComplete((result,error) -> Platform.runLater(() -> {
            if (current!=revision) return;
            if (error!=null) { state.setText("Не удалось проверить состояние"); return; }
            displayedLocalPort=result.port();
            state.setText(result.available() ? "Сервер доступен" : result.processAlive() ? "Процесс запущен" : "Сервер недоступен");
            if (result.available()) state.getStyleClass().add("startup-connected");
            detail.setText(result.managed() ? (result.available()?"Управляемый процесс":"API пока недоступен. Проверьте журнал.") : result.available()?"Внешний процесс · управление недоступно":"Локальный API не отвечает");
            if (result.available()) {
                Label endpoint=new Label("127.0.0.1:"+result.port());
                addresses.getChildren().add(copyRow(endpoint));
                List<String> candidates=LocalServerManager.lanAddresses(result.port());
                if (!candidates.isEmpty()) {
                    Label hint=label("Возможные адреса в сети (если сервер слушает LAN)", "muted"); hint.setWrapText(true);
                    addresses.getChildren().add(hint);
                    for (String candidate:candidates) addresses.getChildren().add(copyRow(new Label(candidate)));
                }
            }
            start.setDisable(result.available() || result.processAlive());
            stop.setDisable(!result.managed()); restart.setDisable(!result.managed() || !result.available());
            use.setDisable(!result.available());
            use.setOnAction(e -> {
                try { ServerAddress address=new ServerAddress("127.0.0.1",result.port()); if(!address.equals(settings.endpoint(installation)) && !forgetSaved())return; settings.saveConnection(address,settings.discovery()); show(serverReturn); }
                catch (BackingStoreException | SecurityException ex) { inform("Не удалось сохранить адрес."); }
            });
        }));
    }

    private HBox copyRow(Label text) {
        HBox row=new HBox(6,text,quiet("Копировать", () -> {
            var content=new javafx.scene.input.ClipboardContent(); content.putString(text.getText());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        })); row.setAlignment(Pos.CENTER_LEFT); return row;
    }

    private void configureProcess(boolean restart) {
        if (restart && !confirm("Перезапуск сервера", "Клиенты потеряют связь, а действующие сеансы будут завершены. Убедитесь, что бои завершены.", "Продолжить")) return;
        Dialog<LocalServerManager.Config> dialog=new Dialog<>();
        dialog.setTitle(restart?"Перезапуск сервера":"Запуск сервера"); styleDialog(dialog);
        ButtonType ok=new ButtonType(restart?"Перезапустить":"Запустить", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(ok,new ButtonType("Отмена", ButtonBar.ButtonData.CANCEL_CLOSE));
        TextField apiPort=new TextField(Integer.toString(displayedLocalPort>0?displayedLocalPort:local.defaultPort()));
        CheckBox lan=new CheckBox("Разрешить подключение по локальной сети");
        lan.setSelected("0.0.0.0".equals(System.getenv("CUS_BIND_ADDRESS")));
        TextField dbHost=new TextField(System.getenv().getOrDefault("CUS_DB_HOST","127.0.0.1"));
        TextField dbPort=new TextField(System.getenv().getOrDefault("CUS_DB_PORT","5432"));
        TextField dbUser=new TextField(System.getenv().getOrDefault("CUS_DB_USER","cus"));
        PasswordField dbPassword=new PasswordField(); dbPassword.setText(System.getenv().getOrDefault("CUS_DB_PASSWORD",""));
        PasswordField initial=new PasswordField(); initial.setPromptText("Только для новой системной БД");
        initial.setText(System.getenv().getOrDefault("CUS_ADMIN_PASSWORD",""));
        CheckBox bundled = new CheckBox("Использовать встроенную PostgreSQL");
        boolean bundledAvailable = local.hasBundledDatabase();
        bundled.setSelected(bundledAvailable && settings.bundledDatabase());
        bundled.setVisible(bundledAvailable); bundled.setManaged(bundledAvailable);
        GridPane grid=new GridPane(); grid.setHgap(12); grid.setVgap(10); grid.setPadding(new Insets(6));
        String[] names={"Порт API","Хост PostgreSQL","Порт PostgreSQL","Пользователь БД","Пароль БД","Первичный пароль секретаря"};
        TextField[] fields={apiPort,dbHost,dbPort,dbUser,dbPassword,initial};
        Label[] fieldLabels=new Label[fields.length];
        for (int i=0;i<fields.length;i++) { Label name=new Label(names[i]); fieldLabels[i]=name; name.setLabelFor(fields[i]); grid.addRow(i,name,fields[i]); GridPane.setHgrow(fields[i],Priority.ALWAYS); }
        grid.add(lan,0,fields.length,2,1);
        Label hint=label("", "muted"); hint.setWrapText(true); hint.setMaxWidth(420);
        Runnable updateDatabase = () -> {
            for (int i=1;i<=4;i++) {
                fields[i].setDisable(bundled.isSelected());
                fields[i].setManaged(!bundled.isSelected()); fields[i].setVisible(!bundled.isSelected());
                fieldLabels[i].setManaged(!bundled.isSelected()); fieldLabels[i].setVisible(!bundled.isSelected());
            }
            hint.setText(bundled.isSelected()
                    ? "Встроенная БД запускается автоматически. При первом запуске задайте пароль секретаря. LAN — только доверенная сеть, без TLS."
                    : "Внешний PostgreSQL должен быть запущен заранее. Пароли не сохраняются. LAN — только доверенная сеть, без TLS.");
        };
        bundled.selectedProperty().addListener((o,old,value)->updateDatabase.run());
        updateDatabase.run();
        Label error=label("", "startup-error"); error.setWrapText(true); error.setMaxWidth(420);
        VBox content=StyledDialogs.content(restart?"Перезапуск сервера":"Запуск сервера",bundled,grid,hint,error); dialog.getDialogPane().setContent(content); dialog.getDialogPane().setPrefWidth(560);
        LocalServerManager.Config[] config={null};
        dialog.getDialogPane().lookupButton(ok).addEventFilter(javafx.event.ActionEvent.ACTION,e -> {
            try {
                if (bundled.isSelected() && !local.bundledDatabaseInitialized() && initial.getText().isBlank())
                    throw new IllegalArgumentException("При первом запуске задайте пароль секретаря (не менее 12 символов).");
                config[0]=new LocalServerManager.Config(Integer.parseInt(apiPort.getText().strip()),lan.isSelected(),dbHost.getText().strip(),bundled.isSelected()?55432:Integer.parseInt(dbPort.getText().strip()),dbUser.getText().strip(),dbPassword.getText(),initial.getText(),bundled.isSelected());
            } catch (IllegalArgumentException ex) { error.setText(ex instanceof NumberFormatException?"Укажите корректные номера портов.":ex.getMessage()); e.consume(); }
        });
        dialog.setResultConverter(button -> button==ok?config[0]:null);
        Optional<LocalServerManager.Config> result=dialog.showAndWait();
        dbPassword.clear(); initial.clear();
        result.ifPresent(c -> {
            if (bundledAvailable) {
                try { settings.saveBundledDatabase(c.bundled()); }
                catch (BackingStoreException | SecurityException ex) { inform("Не удалось сохранить выбор базы данных."); }
            }
            processOperation(() -> restart?local.restart(c):local.start(c));
        });
    }

    private void processOperation(java.util.function.Supplier<CompletableFuture<LocalServerManager.Status>> action) {
        setBusy(true); inform("Выполняется операция…");
        action.get().whenComplete((status,error) -> Platform.runLater(() -> {
            setBusy(false); show(Page.SERVER);
            if (error!=null) {
                Throwable cause=AuthClient.unwrap(error);
                if(cause instanceof LocalServerManager.StopUnconfirmed failure){
                    inform(failure.getMessage());
                    if(confirm("Принудительная остановка",failure.getMessage()+" Незавершённые операции могут быть потеряны. Завершить только ранее запущенный приложением процесс?", "Завершить"))
                        processOperation(()->local.forceStop(failure));
                }else inform(cause instanceof java.io.IOException && cause.getMessage()!=null && !cause.getMessage().contains("http://") ? cause.getMessage() : "Не удалось управлять сервером. Проверьте журнал.");
            } else if (status.processAlive() && !status.available()) inform(status.detail());
        }));
    }

    private void showLogs() {
        long current=revision;
        CompletableFuture.supplyAsync(() -> {
            if (!Files.isRegularFile(local.logPath())) {
                var pgLog=local.bundledLogPath();
                if (pgLog == null || !Files.isRegularFile(pgLog)) return "Журнал ещё не создан.";
                try (RandomAccessFile file=new RandomAccessFile(pgLog.toFile(),"r")) {
                    int size=(int)Math.min(file.length(),32768); byte[] data=new byte[size]; file.seek(file.length()-size); file.readFully(data);
                    return "=== PostgreSQL ===\n"+new String(data,StandardCharsets.UTF_8);
                } catch (java.io.IOException ex) { return "Не удалось прочитать журнал PostgreSQL."; }
            }
            try (RandomAccessFile file=new RandomAccessFile(local.logPath().toFile(),"r")) {
                int size=(int)Math.min(file.length(),65536); byte[] data=new byte[size]; file.seek(file.length()-size); file.readFully(data);
                String apiLog = new String(data,StandardCharsets.UTF_8);
                var pgLog = local.bundledLogPath();
                if (pgLog == null || !Files.isRegularFile(pgLog)) return apiLog;
                try (RandomAccessFile pgFile = new RandomAccessFile(pgLog.toFile(),"r")) {
                    int pgSize = (int)Math.min(pgFile.length(), 32768);
                    byte[] pgData = new byte[pgSize]; pgFile.seek(pgFile.length()-pgSize); pgFile.readFully(pgData);
                    return "=== CUS Server ===\n" + apiLog + "\n=== PostgreSQL ===\n" + new String(pgData, StandardCharsets.UTF_8);
                }
            } catch (java.io.IOException ex) { return "Не удалось прочитать журнал."; }
        }).thenAccept(text -> Platform.runLater(() -> {
            if (current!=revision) return;
            Dialog<Void> dialog=new Dialog<>(); dialog.setTitle("Журнал сервера"); styleDialog(dialog);
            TextArea area=new TextArea(text); area.setEditable(false); area.setWrapText(false); area.setPrefColumnCount(75); area.setPrefRowCount(20);
            dialog.getDialogPane().setPrefWidth(700); dialog.getDialogPane().setContent(StyledDialogs.content("Журнал сервера",area)); dialog.getDialogPane().getButtonTypes().add(new ButtonType("Закрыть", ButtonBar.ButtonData.CANCEL_CLOSE)); dialog.showAndWait();
        }));
    }

    private void connectionSettings() {
        heading("Подключение", settingsReturn);
        ServerAddress initial = settings.endpoint(installation);
        TextField host = new TextField(initial.host());
        host.setPromptText("IP-адрес или имя компьютера");
        host.setAccessibleText("Адрес сервера");
        CheckBox discovery = new CheckBox("Автоматический поиск сервера");
        discovery.setSelected(settings.discovery());
        discovery.setTooltip(new Tooltip("Искать сервер в локальной сети, если сохранённый адрес недоступен."));
        TextField port = new TextField(Integer.toString(initial.port()));
        port.setTextFormatter(new TextFormatter<String>(change -> change.getControlNewText().matches("[0-9]{0,5}") ? change : null));
        Label portLabel = new Label("Порт API"); portLabel.setLabelFor(port);
        VBox advanced = new VBox(6, portLabel, port);
        TitledPane extra = new TitledPane("Дополнительно", advanced);
        extra.setAnimated(false); extra.setExpanded(initial.port() != ServerAddress.DEFAULT_PORT);
        Label status = label("", "muted"); status.setWrapText(true);
        status.setVisible(false); status.setManaged(false);
        ServerAddress[] verified = {null};
        Button check = quiet("Проверить", () -> {});
        check.getStyleClass().add("startup-check");
        check.setMaxWidth(Double.MAX_VALUE);
        Runnable reset = () -> {
            invalidateCheck(); verified[0] = null;
            check.setDisable(false); status.setVisible(false); status.setManaged(false);
            status.getStyleClass().remove("startup-connected");
            notice.setVisible(false); notice.setManaged(false);
        };
        host.textProperty().addListener((obs, old, value) -> reset.run());
        port.textProperty().addListener((obs, old, value) -> reset.run());
        check.setOnAction(event -> {
            try {
                ServerAddress address = readAddress(host, port);
                if (!address.configured()) throw new IllegalArgumentException("Укажите адрес сервера.");
                verified[0] = null;
                status.setText("Подключение…"); status.setVisible(true); status.setManaged(true);
                status.getStyleClass().remove("startup-connected");
                notice.setVisible(false); notice.setManaged(false);
                check.setDisable(true);
                probe(address, result -> {
                    check.setDisable(false);
                    status.setText(result.available() ? statusText(result) : result.detail());
                    if (result.available()) {
                        verified[0] = address; status.getStyleClass().add("startup-connected");
                    }
                });
            } catch (IllegalArgumentException ex) { inform(ex.getMessage()); }
        });
        Button save = primary("Сохранить", () -> {
            try {
                ServerAddress address = readAddress(host, port);
                if(!address.equals(settings.endpoint(installation)) && !forgetSaved()) return;
                settings.saveConnection(address, discovery.isSelected());
                if (address.equals(verified[0])) settings.rememberSuccessful(address);
                show(settingsReturn);
            } catch (IllegalArgumentException ex) { inform(ex.getMessage()); }
            catch (BackingStoreException | SecurityException ex) { inform("Не удалось сохранить настройки."); }
        });
        save.setDefaultButton(true);
        body.getChildren().add(host);
        HBox shortcuts = new HBox(4);
        if (installation.supportsLocalServer()) shortcuts.getChildren().add(quiet("Этот компьютер", () -> {
            host.setText("127.0.0.1"); port.setText(Integer.toString(ServerAddress.DEFAULT_PORT));
        }));
        if (settings.lastSuccessful().configured() && !settings.lastSuccessful().equals(initial)) {
            shortcuts.getChildren().add(quiet("Последний доступный", () -> {
                host.setText(settings.lastSuccessful().host()); port.setText(Integer.toString(settings.lastSuccessful().port()));
            }));
        }
        if (!shortcuts.getChildren().isEmpty()) body.getChildren().add(shortcuts);
        HBox actions = new HBox(8, check, save);
        HBox.setHgrow(check, Priority.ALWAYS); HBox.setHgrow(save, Priority.ALWAYS);
        body.getChildren().addAll(discovery, extra, status, actions);
    }

    private static ServerAddress readAddress(TextField host, TextField port) {
        int p = port.getText().isBlank() ? ServerAddress.DEFAULT_PORT : Integer.parseInt(port.getText());
        return new ServerAddress(host.getText(), p);
    }

    @FXML private void openSettings() {
        if (busy || page == Page.SETTINGS || page == Page.WORKSPACE) return;
        settingsReturn = page;
        show(Page.SETTINGS);
    }

    @FXML private void openServer() {
        if (busy || !installation.supportsLocalServer() || page == Page.SERVER || page == Page.WORKSPACE) return;
        serverReturn = page;
        show(Page.SERVER);
    }

    @FXML private void toggleTheme() {
        try { settings.saveTheme(!settings.dark()); applyTheme(); }
        catch (BackingStoreException | SecurityException ex) { inform("Не удалось сохранить тему."); }
    }

    private void applyTheme() {
        root.getStyleClass().remove("dark");
        if (settings.dark()) root.getStyleClass().add("dark");
        themeButton.setText(settings.dark() ? "Светлая тема" : "Тёмная тема");
        if(startupBrand!=null)startupBrand.setDark(settings.dark());
        if(tournaments!=null)tournaments.updateTheme();if(officials!=null)officials.updateTheme();
    }

    private void heading(String title, Page back) {
        Button button = quiet("Назад", () -> show(back));
        button.setGraphic(icon("M19 12 H5 M12 5 L5 12 L12 19"));
        body.getChildren().addAll(button, label(title, "startup-title"));
    }

    private void inform(String message) {
        notice.setText(message); notice.setVisible(true); notice.setManaged(true);
    }

    private static Label label(String text, String style) {
        Label label = new Label(text); label.getStyleClass().add(style); return label;
    }

    private static Button primary(String text, Runnable action) {
        Button button = new Button(text); button.getStyleClass().addAll("primary-button", "startup-submit");
        button.setMaxWidth(Double.MAX_VALUE); button.setOnAction(event -> action.run()); return button;
    }

    private static Button quiet(String text, Runnable action) {
        Button button = new Button(text); button.getStyleClass().add("startup-quiet");
        button.setOnAction(event -> action.run()); return button;
    }

    private static Button choice(String text, String path, Runnable action) {
        Label label = new Label(text); label.setMouseTransparent(true);
        Region spacer = new Region(); HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox graphic = new HBox(10, icon(path), label, spacer, icon("M9 5 L16 12 L9 19"));
        graphic.setAlignment(Pos.CENTER_LEFT); graphic.setMouseTransparent(true);
        Button button = new Button(); button.getStyleClass().add("startup-choice");
        button.setGraphic(graphic); button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        // Bind graphic width to actual content area so the arrow stays at the right edge.
        graphic.prefWidthProperty().bind(javafx.beans.binding.Bindings.max(0, button.widthProperty().subtract(38)));
        graphic.setMinWidth(0);
        button.setMaxWidth(Double.MAX_VALUE); button.setAccessibleText(text);
        button.setOnAction(event -> action.run()); return button;
    }

    private static Node icon(String path) {
        SVGPath svg = new SVGPath(); svg.setContent(path); svg.getStyleClass().add("nav-icon");
        StackPane holder = new StackPane(svg); holder.setMinSize(24, 24);
        holder.setPrefSize(24, 24); holder.setMaxSize(24, 24); return holder;
    }
}
