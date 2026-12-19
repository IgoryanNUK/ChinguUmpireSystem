package ru.cus.client.ui.referee;

import javafx.animation.*;
import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.Line;
import javafx.util.Duration;
import ru.cus.hardware.SerialJudgeController;
import ru.cus.client.ui.CompactNavigation;
import ru.cus.client.ui.BrandAssets;
import ru.cus.client.ui.tournaments.StyledDialogs;
import ru.cus.hardware.CusProtocol.PortState;
import javafx.scene.shape.Circle;
import ru.cus.scoring.FightEngine;
import static ru.cus.scoring.FightEngine.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Judicial workspace: a single session for both standalone and bracket fights. */
public final class RefereeView extends VBox {
    private enum Screen { BRACKET, FREE, MATCH, QUEUE }
    private final DemoBracket bracket = new DemoBracket();
    private final ScoreboardWindow scoreboard = ScoreboardWindow.shared();
    private final StackPane body = new StackPane();
    private final HBox topBar;
    private final Button bracketNav, freeNav, matchNav, display, scheduleNav;
    private final CompactNavigation rail;
    private final Timeline ticker;
    private final List<String> freeResults = new ArrayList<>();
    private Screen current = Screen.BRACKET;
    private FightEngine engine;
    private int match = -1; // -1 = standalone
    private Config bracketConfig = Config.defaults();
    private boolean simulation;
    private SerialJudgeController hardware;
    private boolean connectionEnabled = true;
    private String selectedPort; // null = automatic discovery
    private static final long FEEDBACK_NANOS = 100_000_000L;
    private final long[][] pulseUntil = new long[4][2];
    private final Button hardwareButton;
    private final Circle[] judgeStatus = new Circle[4];
    private final Tooltip[] judgeTips = new Tooltip[4];
    private long acceptAfter = System.nanoTime();
    private Participant freeRed = new Participant("Иванов Артём", "Чингу"), freeBlue = new Participant("Петров Максим", "Спарта");
    private Config freeConfig = Config.defaults();
    private Label timer, phase, redTotal, blueTotal, context;
    private MarqueeText redName, blueName, redClub, blueClub;
    private Button start, advance, extra, finish, sim, timeEdit, restart, swap, settings;
    private final Button[][] judgeScores = new Button[4][2];
    private final VBox[] judgeCards = new VBox[4];
    private final Button[][] sanctions = new Button[2][2], minus = new Button[2][2];
    private VBox logRows;
    private int renderedEvents = -1;

    /** The tournament host owns persistence. Demo and free bouts never call these methods. */
    public interface OfficialActions {
        void finish(Outcome outcome,Snapshot snapshot,String reason,Runnable committed);
        void cancel(Runnable committed);
    }
    private final boolean managed;
    private Node queueView,scheduleView,tulView;
    private OfficialActions official;
    private String officialContext="";
    private boolean officialRound, officialSwapped;
    public RefereeView(){this(null);}
    public RefereeView(String matName) {
        super(9); managed=matName!=null; getStyleClass().add("referee-view"); setMinSize(0,0);
        getStylesheets().add(java.util.Objects.requireNonNull(getClass().getResource("/styles/referee-feedback.css")).toExternalForm());
        bracketNav = button("Пульки", ()->navigate(Screen.BRACKET));
        freeNav = button("Свободный бой", ()->navigate(Screen.FREE));
        matchNav = button(managed?"Бой":"Поединок", ()->navigate(Screen.MATCH));
        display = button("Табло", ()->scoreboard.open(getScene().getWindow(),engine==null?null:engine.snapshot()));
        scheduleNav=button("Очередь боёв",()->navigate(Screen.QUEUE));
        hardwareButton = button("Поиск блока…", this::configureHardware);
        HBox top=managed?new HBox(6,label(matName,"section-title"),spacer(),hardwareButton):new HBox(6,bracketNav,freeNav,matchNav,spacer(),hardwareButton,label("Ковёр 1","muted"),display);
        topBar=top;top.setAlignment(Pos.CENTER_LEFT);body.setMinSize(0,0);
        if(managed){
            scoreboard.mat(matName);rail=new CompactNavigation();
            var brand=new BrandAssets(true,getScene()!=null&&getScene().getRoot().getStyleClass().contains("dark"));rail.getChildren().add(brand);rail.expandedOnly(brand);
            for(Button b:List.of(scheduleNav,bracketNav,matchNav,freeNav,display)){b.getStyleClass().remove("quiet-button");b.getStyleClass().add("nav-button");rail.getChildren().add(b);rail.register(b,"");}
            var spacer=new Region();VBox.setVgrow(spacer,Priority.ALWAYS);rail.getChildren().add(spacer);
            VBox workspace=new VBox(8,top,body);VBox.setVgrow(body,Priority.ALWAYS);workspace.setMinSize(0,0);HBox.setHgrow(workspace,Priority.ALWAYS);
            HBox layout=new HBox(10,rail,workspace);layout.setMinSize(0,0);getChildren().add(layout);VBox.setVgrow(layout,Priority.ALWAYS);
        }else{rail=null;getChildren().addAll(top,body);VBox.setVgrow(body,Priority.ALWAYS);}
        renderScreen(managed?Screen.QUEUE:Screen.BRACKET);
        ticker = new Timeline(new KeyFrame(Duration.millis(40),e->{readHardware();refresh();})); ticker.setCycleCount(Animation.INDEFINITE);
        addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e->{
            if(current==Screen.MATCH && timer!=null && e.getCode()==javafx.scene.input.KeyCode.SPACE && engine!=null && !engine.snapshot().finished() && !(getScene().getFocusOwner() instanceof TextInputControl)){
                toggleTimer();e.consume();
            }
        });
        sceneProperty().addListener((obs,old,next)->{
            if(next==null){pauseForNavigation();ticker.stop();stopHardware();}
            else {startHardware();ticker.play();refresh();}
        });
    }
    private void toggleTimer() {
        if(engine.snapshot().running())engine.pause();
        else { acceptAfter=System.nanoTime(); engine.start(); }
        refresh();
    }
    private void startHardware() {
        if(hardware!=null||!connectionEnabled)return;
        acceptAfter=System.nanoTime();
        hardware=selectedPort==null?SerialJudgeController.automatic():new SerialJudgeController(selectedPort);
    }
    private void stopHardware() {
        if(hardware!=null){hardware.close();hardware=null;}
        refreshHardware();
    }
    private void configureHardware() {
        pauseForNavigation();
        Dialog<ButtonType> d=dialog("Блок управления");
        ComboBox<SerialJudgeController.PortOption> devices=new ComboBox<>();
        devices.setMaxWidth(Double.MAX_VALUE); devices.setPromptText("Выберите устройство");
        try { devices.getItems().setAll(SerialJudgeController.devices()); }
        catch(RuntimeException | LinkageError ex){error("Не удалось получить список устройств. Проверьте подключение.");return;}
        String active=hardware==null?selectedPort:hardware.state().portName();
        if(active!=null)devices.getItems().stream().filter(p->p.name().equals(active)).findFirst().ifPresent(devices::setValue);
        if(devices.getValue()==null) {
            var candidates=devices.getItems().stream().filter(SerialJudgeController.PortOption::usbCandidate).toList();
            if(candidates.size()==1)devices.setValue(candidates.getFirst());
            else if(devices.getItems().size()==1)devices.setValue(devices.getItems().getFirst());
        }
        ButtonType manual=new ButtonType("Подключить выбранное",ButtonBar.ButtonData.OTHER);
        ButtonType disconnect=new ButtonType("Отключить",ButtonBar.ButtonData.OTHER);
        d.getDialogPane().getButtonTypes().addAll(manual,disconnect);styleDialog(d);
        ((Button)d.getDialogPane().lookupButton(ButtonType.OK)).setText("Автопоиск");
        ((Button)d.getDialogPane().lookupButton(manual)).disableProperty().bind(devices.valueProperty().isNull());
        Label status=label(hardwareButton.getText(),"section-title");
        status.textProperty().bind(hardwareButton.textProperty());
        Label hint=label("Обычно блок подключается автоматически. Если это не произошло, выберите устройство ниже.","muted");hint.setWrapText(true);
        VBox content=new VBox(10,status,hint,devices);content.setPrefWidth(420);
        d.getDialogPane().setContent(content);
        Optional<ButtonType> result=d.showAndWait();
        status.textProperty().unbind();
        if(result.isEmpty()||result.get()==ButtonType.CANCEL)return;
        if(result.get()==disconnect){connectionEnabled=false;stopHardware();return;}
        if(result.get()!=manual&&result.get()!=ButtonType.OK)return;
        if(result.get()==manual&&devices.getValue()==null)return;
        stopHardware(); connectionEnabled=true;
        selectedPort=result.get()==manual?devices.getValue().name():null;
        simulation=false;startHardware();refresh();
    }
    private void readHardware() {
        if(hardware==null)return;
        SerialJudgeController.Received event;
        while((event=hardware.poll())!=null){
            if(current!=Screen.MATCH||engine==null||timer==null)continue;
            var p=event.press();
            if(p.judge()>4)continue;
            Corner corner=Corner.valueOf(p.side().name());
            // Feedback reports a physical press, not a point. It also works before start, on pause and during breaks.
            if(System.nanoTime()-event.receivedNanos()<1_000_000_000L)flashJudgePress(p.judge(),corner);
            // Only the engine can accept a point. Never score pre-start/stale-channel inputs or duplicate simulator input.
            if(!simulation && event.connectedAtReceipt() && event.receivedNanos()-acceptAfter>=0)
                engine.acceptJudgePressAt(p.judge(),corner,event.receivedNanos());
        }
    }
    private void refreshHardware() {
        var state=hardware==null?null:hardware.state();
        String text=state==null?(connectionEnabled?"Поиск блока…":"Блок отключён"):switch(state.link()){
            case SEARCHING->"Поиск блока…";
            case SELECT_PORT->"Выберите устройство";
            case OPENING,WAITING->"Подключение блока…";
            case ONLINE->"Пульты: "+state.judges().subList(0,4).stream().filter(v->v==PortState.CONNECTED).count()+"/4";
            case LOST->"Нет связи с блоком";
            case UNRECOGNIZED->"Блок не найден";
            case CLOSED->"Блок отключён";
        };
        if(!text.equals(hardwareButton.getText()))hardwareButton.setText(text);
        if(hardwareButton.getTooltip()==null)hardwareButton.setTooltip(new Tooltip("Блок управления судейскими пультами"));
        for(int i=0;i<4;i++)if(judgeStatus[i]!=null){
            PortState status=state==null?PortState.UNKNOWN:state.judges().get(i);
            String color=simulation?"#A78BFA":switch(status){case CONNECTED->"#22C55E";case DISCONNECTED->"#EF4444";case UNKNOWN,DISABLED->"#858596";};
            judgeStatus[i].setFill(javafx.scene.paint.Color.web(color));
            judgeTips[i].setText(simulation?"Симуляция":switch(status){case CONNECTED->"Пульт подключён";case DISCONNECTED->"Пульт отключён";case DISABLED->"Канал выключен";case UNKNOWN->"Нет данных о пульте";});
        }
    }
    private void flashJudgePress(int judgeNumber, Corner corner) {
        if(judgeNumber>=1&&judgeNumber<=4)pulseUntil[judgeNumber-1][corner.ordinal()]=System.nanoTime()+FEEDBACK_NANOS;
    }
    /** Simulated input, with the same feedback and the same engine scoring rules. */
    public void onJudgePress(int judgeNumber, Corner corner) {
        if(engine==null)return;
        flashJudgePress(judgeNumber,corner);
        engine.acceptJudgePress(judgeNumber,corner);
        refresh();
    }
    public void pauseForNavigation() { if(engine!=null)engine.pause(); refresh(); }
    public void addWorkspaceControls(Node... controls){if(managed)topBar.getChildren().addAll(controls);}
    public void addWorkspaceExit(Button exit){if(!managed)return;exit.getStyleClass().removeAll("quiet-button","tournament-action");exit.getStyleClass().add("nav-button");rail.getChildren().add(exit);rail.register(exit,"");}
    public void setFightQueue(Node value){scheduleView=value;if(current==Screen.QUEUE)renderScreen(Screen.QUEUE);}
    public void showFightQueue(){navigate(Screen.QUEUE);}
    public void setPreparation(List<ScoreboardWindow.Prepared> prepared){scoreboard.prepare(prepared);}
    public void beginTul(Participant red,Participant blue,String caption,ScoreboardWindow.Prepared audience,java.util.function.BiConsumer<Integer,Integer> finish,Runnable cancel){
        if(!managed||hasOfficial())throw new IllegalStateException("Official bout already open");
        pauseForNavigation();engine=null;timer=null;stopHardware();officialContext=caption;tulView=new TulFightView(red,blue,caption,finish,()->{if(confirm("Отменить бой","Попытка будет отменена. Бой можно провести заново."))cancel.run();});
        hardwareButton.setVisible(false);hardwareButton.setManaged(false);scoreboard.tul(audience);renderScreen(Screen.MATCH);
    }
    public void remoteClosed(){if(tulView!=null)tulCommitted();else if(official!=null){pauseForNavigation();officialCommitted();}}
    public void tulCommitted(){tulView=null;hardwareButton.setVisible(true);hardwareButton.setManaged(true);scoreboard.idle();renderScreen(Screen.BRACKET);}

    public void setQueueView(Node queue){queueView=queue;if(managed&&current==Screen.BRACKET)renderScreen(Screen.BRACKET);}
    public void showQueue(){navigate(Screen.BRACKET);}
    public boolean hasOfficial(){return official!=null||tulView!=null;}
    public boolean readyForOfficial(){return !hasOfficial()&&canReplace();}
    public void beginOfficial(Participant red,Participant blue,Config config,String caption,boolean round,OfficialActions actions){
        if(!managed||hasOfficial())throw new IllegalStateException("Official bout already open");
        startHardware();scoreboard.boutCaption(caption);
        official=actions;officialSwapped=false;officialContext=caption;officialRound=round;simulation=false;create(red,blue,config,-1);
    }
    public boolean canExitManaged(){if(hasOfficial()){pauseForNavigation();return confirm("Незавершённый бой","Официальная попытка останется на сервере, но локальный счёт и время будут потеряны. После входа откройте незавершённый бой и начните заново либо снимите с боя. Выйти?");}return true;}
    public void dispose(){pauseForNavigation();ticker.stop();stopHardware();scoreboard.prepare(List.of());scoreboard.idle();}
    private void navigate(Screen target) {
        if(!managed&&target==Screen.MATCH&&engine==null)return;
        if(managed&&target==Screen.FREE&&hasOfficial())return;
        if(target!=Screen.MATCH)pauseForNavigation();if(target==Screen.FREE&&!hasOfficial())startHardware();
        if(managed&&target==Screen.FREE&&engine!=null&&match==-1&&!engine.snapshot().finished()){renderScreen(Screen.MATCH);return;}
        if(managed&&target==Screen.MATCH&&!hasOfficial()&&engine==null){current=Screen.MATCH;pauseForNavigation();renderIdle();return;}
        renderScreen(target);
    }
    private void renderIdle(){
        for(Button b:List.of(bracketNav,freeNav,matchNav,scheduleNav))b.getStyleClass().remove("ref-nav-active");matchNav.getStyleClass().add("ref-nav-active");
        Label hint=label("Нет открытого боя","section-title");VBox empty=new VBox(10,hint,button("Очередь боёв",this::showFightQueue));empty.setAlignment(Pos.CENTER);
        body.getChildren().setAll(empty);timer=null;refresh();
    }
    private void renderScreen(Screen target) {
        current=target;
        if(managed&&target==Screen.MATCH&&engine==null&&tulView==null){renderIdle();return;}
        for(Button b:List.of(bracketNav,freeNav,matchNav,scheduleNav))b.getStyleClass().remove("ref-nav-active");
        (target==Screen.QUEUE?scheduleNav:target==Screen.BRACKET?bracketNav:target==Screen.FREE?freeNav:matchNav).getStyleClass().add("ref-nav-active");
        body.getChildren().setAll(switch(target){case BRACKET->managed?(queueView==null?new Label("Загрузка пулек…"):queueView):bracketView();case FREE->freeView();case MATCH->tulView!=null?tulView:matchView();case QUEUE->scheduleView==null?new Label("Загрузка очереди…"):scheduleView;});
        refresh();
    }
    private boolean canReplace() {
        if(hasOfficial())return false;
        if(engine==null || engine.snapshot().finished())return true;
        Snapshot s=engine.snapshot();
        if(!s.started() && s.events().isEmpty())return true;
        engine.pause(); refresh();
        return confirm("Незавершённый бой", "Аннулировать текущий поединок и начать новый?");
    }
    private void create(Participant red, Participant blue, Config config, int matchIndex) {
        acceptAfter=System.nanoTime();for(long[] row:pulseUntil)java.util.Arrays.fill(row,0);engine = new FightEngine(red,blue,config); match=matchIndex;renderedEvents=-1;renderScreen(Screen.MATCH);
    }
    private void openMatch(int index) {
        if(!bracket.ready(index))return;
        if(engine!=null&&match==index&&!engine.snapshot().finished()){renderScreen(Screen.MATCH);return;}
        if(!canReplace())return;
        if(bracket.result(index)!=null){
            String question=index<2?"Результат этого боя и результат финала (если есть) будут сброшены.":"Результат финала будет сброшен.";
            if(!confirm("Повторить бой",question))return;
            bracket.clearResult(index);
        }
        create(bracket.participant(index,true),bracket.participant(index,false),bracketConfig,index);
    }
    private void swapCorners() {
        if(engine==null||engine.snapshot().finished())return;
        engine.pause();Snapshot s=engine.snapshot();refresh();
        if(official!=null){
            if((s.started()||!s.events().isEmpty())&&!confirm("Поменять углы","Очки и санкции останутся у соответствующих спортсменов. Продолжить со сменой цветов?"))return;
            engine.swapCorners();officialSwapped=!officialSwapped;acceptAfter=System.nanoTime();
            for(long[] row:pulseUntil)java.util.Arrays.fill(row,0);
            renderedEvents=-1;refresh();return;
        }
        if((s.started()||!s.events().isEmpty())&&!confirm("Поменять углы", "Счёт, санкции и таймер будут сброшены. Начать бой с переставленными углами?"))return;
        if(match>=0){bracket.swap(match);create(bracket.participant(match,true),bracket.participant(match,false),s.config(),match);}
        else{freeRed=s.blue();freeBlue=s.red();create(freeRed,freeBlue,s.config(),-1);}
    }
    private void repeat() {
        if(engine==null)return; engine.pause();Snapshot s=engine.snapshot();refresh();
        if(official!=null){if(confirm("Отменить бой","Текущая попытка будет отменена. Бой можно будет начать заново из пульки."))official.cancel(this::officialCommitted);return;}
        if(!confirm("Провести бой заново", "Сбросить счёт, санкции, журнал и таймер?"))return;
        if(match>=0)bracket.clearResult(match);
        create(s.red(),s.blue(),s.config(),match);
    }
    private Node bracketView() {
        Label caption=label("Спарринг · 15–17 лет · до 58 кг","section-title");
        HBox toolbar = new HBox(10,caption,spacer(),button("Редактировать пульку",this::editBracket),button("Раунды",this::editBracketConfig));toolbar.setAlignment(Pos.CENTER_LEFT);
        VBox left = new VBox(10,label("Полуфиналы","muted"),matchCard(0),matchCard(1)); left.setMinWidth(0);left.setAlignment(Pos.CENTER_LEFT);
        VBox right = new VBox(10,label("Финал","muted"),matchCard(2));right.setMinWidth(0);right.setAlignment(Pos.CENTER_LEFT);
        HBox tree=new HBox(0,left,connector(),right); tree.setAlignment(Pos.CENTER);HBox.setHgrow(left,Priority.ALWAYS);HBox.setHgrow(right,Priority.ALWAYS);left.setPrefWidth(390);right.setPrefWidth(390);
        VBox frame=new VBox(18,toolbar,tree);frame.getStyleClass().add("panel");VBox.setVgrow(tree,Priority.ALWAYS);
        return frame;
    }
    private Pane connector(){
        Pane p=new Pane();p.setMinWidth(42);p.setPrefWidth(62);p.setMaxWidth(62);p.setMinHeight(150);p.setMaxHeight(250);
        Line a=new Line(), b=new Line(), c=new Line(), d=new Line();
        a.startYProperty().bind(p.heightProperty().multiply(.27));a.endYProperty().bind(a.startYProperty());a.endXProperty().bind(p.widthProperty().divide(2));
        b.startYProperty().bind(p.heightProperty().multiply(.73));b.endYProperty().bind(b.startYProperty());b.endXProperty().bind(a.endXProperty());
        c.startXProperty().bind(a.endXProperty());c.endXProperty().bind(a.endXProperty());c.startYProperty().bind(a.startYProperty());c.endYProperty().bind(b.startYProperty());
        d.startXProperty().bind(a.endXProperty());d.endXProperty().bind(p.widthProperty());d.startYProperty().bind(p.heightProperty().divide(2));d.endYProperty().bind(d.startYProperty());
        for(Line line:List.of(a,b,c,d)){line.getStyleClass().add("ref-connector");line.setManaged(false);}p.getChildren().addAll(a,b,c,d);return p;
    }
    private VBox matchCard(int index) {
        var result=bracket.result(index);
        VBox box=new VBox(7);box.getStyleClass().add("ref-card");box.setMaxWidth(Double.MAX_VALUE);
        Label id=label("Бой "+(24+index),"muted");
        box.getChildren().add(id);
        for(boolean red:new boolean[]{true,false}){
            Participant p=bracket.participant(index,red);
            Label n=label(p==null?"Победитель полуфинала":p.name(),red?"ref-red":"ref-blue");n.setMinWidth(0);n.setMaxWidth(Double.MAX_VALUE);n.setTextOverrun(OverrunStyle.ELLIPSIS);HBox.setHgrow(n,Priority.ALWAYS);
            HBox row=new HBox(8,n);row.setAlignment(Pos.CENTER_LEFT);row.getStyleClass().add(red?"ref-slot-red":"ref-slot-blue");
            if(result!=null&&p!=null&&p==result.winner())row.getChildren().add(label("✓","ref-bold"));box.getChildren().add(row);
        }
        Button action=button(result!=null?"Повторить":engine!=null&&match==index&&!engine.snapshot().finished()?"Продолжить":"Провести бой",()->openMatch(index));action.getStyleClass().add("primary-button");action.setDisable(!bracket.ready(index));
        Button change=button("⇄",()->swapBracket(index));change.setTooltip(new Tooltip("Поменять углы"));change.setDisable(result!=null||!bracket.ready(index));
        HBox foot=new HBox(6,result==null?new Region():label(result.score(),"ref-bold"),spacer(),change,action);foot.setAlignment(Pos.CENTER_RIGHT);box.getChildren().add(foot);return box;
    }
    private void swapBracket(int index){
        if(engine!=null&&match==index&&!engine.snapshot().finished()){swapCorners();return;}
        bracket.swap(index);renderScreen(Screen.BRACKET);
    }
    private void editBracket(){
        Dialog<ButtonType> d=dialog("Редактировать пульку");GridPane g=formGrid();TextField[] names=new TextField[4],clubs=new TextField[4];
        for(int i=0;i<4;i++){names[i]=field(bracket.slot(i).name(),"Фамилия и имя");clubs[i]=field(bracket.slot(i).club(),"Клуб");g.addRow(i,label((i/2+1)+" / "+(i%2==0?"К":"С"),"muted"),names[i],clubs[i]);}
        d.getDialogPane().setContent(g);if(!accepted(d))return;
        try{Participant[] p=new Participant[4];for(int i=0;i<4;i++)p[i]=new Participant(names[i].getText(),clubs[i].getText());
            if(engine!=null&&match>=0&&!engine.snapshot().finished()&&!canReplace())return;
            if((bracket.result(0)!=null||bracket.result(1)!=null||bracket.result(2)!=null)&&!confirm("Изменить пульку","Все результаты этой пульки будут сброшены."))return;
            bracket.edit(p);if(match>=0){engine=null;scoreboard.idle();}renderScreen(Screen.BRACKET);
        }catch(IllegalArgumentException ex){error(ex.getMessage());}
    }
    private void editBracketConfig(){Optional<Config> c=configDialog(bracketConfig);c.ifPresent(value->bracketConfig=value);}
    private Node freeView(){
        TextField rn=field(managed&&freeResults.isEmpty()&&engine==null?"":freeRed.name(),"Фамилия и имя"),rc=field(managed&&freeResults.isEmpty()&&engine==null?"":freeRed.club(),"Клуб"),bn=field(managed&&freeResults.isEmpty()&&engine==null?"":freeBlue.name(),"Фамилия и имя"),bc=field(managed&&freeResults.isEmpty()&&engine==null?"":freeBlue.club(),"Клуб");
        VBox r=new VBox(8,label("Красный","ref-red"),rn,rc),b=new VBox(8,label("Синий","ref-blue"),bn,bc);r.getStyleClass().add("ref-card");b.getStyleClass().add("ref-card");HBox corners=new HBox(12,r,b);HBox.setHgrow(r,Priority.ALWAYS);HBox.setHgrow(b,Priority.ALWAYS);r.setMaxWidth(Double.MAX_VALUE);b.setMaxWidth(Double.MAX_VALUE);
        Spinner<Integer> rounds=spinner(1,Config.MAX_ROUNDS,freeConfig.rounds()), duration=spinner(1,Config.MAX_SECONDS,freeConfig.roundSeconds()), rest=spinner(0,Config.MAX_SECONDS,freeConfig.breakSeconds()), ex=spinner(1,Config.MAX_SECONDS,freeConfig.extraSeconds());
        GridPane form=formGrid();form.addRow(0,label("Раунды"),rounds,label("Раунд, с"),duration);form.addRow(1,label("Перерыв, с"),rest,label("Доп. раунд, с"),ex);
        Button swap=button("⇄ Поменять углы",()->{String n=rn.getText(),c=rc.getText();rn.setText(bn.getText());rc.setText(bc.getText());bn.setText(n);bc.setText(c);});
        Button go=button("Провести бой",()->{try{Participant red=new Participant(rn.getText(),rc.getText()),blue=new Participant(bn.getText(),bc.getText());Config cfg=new Config(number(rounds),number(duration),number(rest),number(ex));if(!canReplace())return;freeRed=red;freeBlue=blue;freeConfig=cfg;create(red,blue,cfg,-1);}catch(IllegalArgumentException e){error(e.getMessage());}});go.getStyleClass().add("primary-button");
        VBox box=new VBox(14,label("Свободный поединок","section-title"),corners,form,new HBox(8,swap,spacer(),go));box.getStyleClass().add("panel");box.setMaxWidth(800);box.setMaxHeight(Region.USE_PREF_SIZE);
        if(engine!=null&&match==-1&&engine.snapshot().finished())box.getChildren().add(button("Повторить предыдущий бой",this::repeat));
        if(!freeResults.isEmpty()){Label last=label(freeResults.getLast(),"muted");last.setWrapText(true);box.getChildren().addAll(new Separator(),last);}
        StackPane outer=new StackPane(box);outer.setAlignment(Pos.TOP_CENTER);return outer;
    }
    private Node matchView(){
        context=label("","muted");sim=button(simulation?"Симуляция ✓":"Симуляция",()->{simulation=!simulation;acceptAfter=System.nanoTime();refresh();});
        swap=button("⇄ Углы",this::swapCorners);restart=button(official!=null?"Отменить бой":"Заново",this::repeat);settings=button("Настройки боя",this::editActiveConfig);
        HBox bar=new HBox(6,context,spacer(),sim,swap,restart,settings);bar.setAlignment(Pos.CENTER_LEFT);
        redName=new MarqueeText("",19,true,"ref-marquee-name");blueName=new MarqueeText("",19,true,"ref-marquee-name");redClub=new MarqueeText("",13,false,"tul-marquee-club");blueClub=new MarqueeText("",13,false,"tul-marquee-club");redTotal=label("","ref-total","ref-red");blueTotal=label("","ref-total","ref-blue");
        VBox r=corner(redName,redClub,redTotal,"ref-red-panel"), b=corner(blueName,blueClub,blueTotal,"ref-blue-panel");
        phase=label("","ref-phase");timer=label("","ref-timer");timer.setOnMouseClicked(e->editTime());timer.setTooltip(new Tooltip("Изменить время"));
        start=button("Старт",this::toggleTimer);start.getStyleClass().add("primary-button");start.setMaxWidth(Double.MAX_VALUE);
        timeEdit=button("Время",this::editTime);advance=button("Далее",()->{engine.pause();refresh();if(confirm("Следующий этап","Завершить текущий этап досрочно?")){acceptAfter=System.nanoTime();engine.advance();refresh();}});
        HBox clockActions=new HBox(6,timeEdit,advance);clockActions.setAlignment(Pos.CENTER);VBox clock=new VBox(3,phase,timer,start,clockActions);clock.setAlignment(Pos.CENTER);clock.getStyleClass().add("ref-clock");clock.setMinWidth(0);
        GridPane hero=threeColumns(36,28,36);hero.setHgap(10);hero.addRow(0,r,clock,b);RowConstraints grow=new RowConstraints();grow.setVgrow(Priority.ALWAYS);hero.getRowConstraints().add(grow);hero.setMinHeight(160);VBox.setVgrow(hero,Priority.ALWAYS);
        GridPane pen=threeColumns(36,28,36);pen.setHgap(10);pen.setVgap(3);pen.getStyleClass().add("ref-sanctions");
        for(int i=0;i<2;i++){
            final Sanction type=Sanction.values()[i];
            for(int j=0;j<2;j++){
                final Corner side=Corner.values()[j];Button count=button("0",()->{engine.changeSanction(side,type,1);refresh();});count.getStyleClass().addAll("ref-count",j==0?"ref-red":"ref-blue");count.setTooltip(new Tooltip("Добавить: "+(i==0?"замечание":"предупреждение")));count.setAccessibleText("Добавить "+type+" "+side);
                Button less=button("−",()->{engine.changeSanction(side,type,-1);refresh();});less.getStyleClass().add("ref-minus");less.setTooltip(new Tooltip("Снять санкцию"));
                sanctions[i][j]=count;minus[i][j]=less;HBox cell=j==0?new HBox(4,less,count):new HBox(4,count,less);cell.setAlignment(Pos.CENTER);pen.add(cell,j==0?0:2,i);
            }
            Label middle=label(i==0?"Замечания":"Предупреждения","ref-pen-label");middle.setMaxWidth(Double.MAX_VALUE);middle.setAlignment(Pos.CENTER);pen.add(middle,1,i);
        }
        GridPane judges=new GridPane();judges.setMaxWidth(860);judges.setAlignment(Pos.CENTER);judges.setHgap(8);judges.setVgap(6);for(int i=0;i<2;i++){ColumnConstraints cc=new ColumnConstraints();cc.setPercentWidth(50);judges.getColumnConstraints().add(cc);}
        for(int i=0;i<4;i++){
            int judge=i+1;for(int j=0;j<2;j++){Corner side=Corner.values()[j];Button score=button("0",()->{if(simulation)onJudgePress(judge,side);});score.getStyleClass().addAll("ref-judge-value",j==0?"ref-red":"ref-blue");score.setMinWidth(66);score.setPrefWidth(80);score.setMaxWidth(100);judgeScores[i][j]=score;}
            Label number=label("Судья "+judge,"ref-judge-number");
            Circle dot=new Circle(4);judgeStatus[i]=dot;judgeTips[i]=new Tooltip("Нет данных о пульте");
            HBox heading=new HBox(5,dot,number);heading.setAlignment(Pos.CENTER);Tooltip.install(heading,judgeTips[i]);
            Label separator=label(":","ref-judge-separator");
            HBox values=new HBox(4,judgeScores[i][0],separator,judgeScores[i][1]);values.setAlignment(Pos.CENTER);
            VBox card=new VBox(1,heading,values);card.setAlignment(Pos.CENTER);card.getStyleClass().add("ref-judge-card");judgeCards[i]=card;judges.add(card,(i==0||i==3)?0:1,i<2?0:1);
        }
        extra=button("Доп. раунд",()->{engine.extraRound();refresh();});finish=button("Завершить бой",this::finish);finish.getStyleClass().add("primary-button");
        HBox actions=new HBox(8,spacer(),extra,finish);actions.setAlignment(Pos.CENTER_RIGHT);
        logRows=new VBox(4);ScrollPane scroll=new ScrollPane(logRows);scroll.setFitToWidth(true);scroll.setPrefViewportHeight(110);scroll.setMaxHeight(125);scroll.getStyleClass().add("ref-log-scroll");
        TitledPane journal=new TitledPane("Журнал · 0",scroll);journal.setExpanded(false);journal.getStyleClass().add("ref-journal");
        // Refresh updates the title only when the number of events changes.
        logRows.getProperties().put("journal",journal);renderedEvents=-1;
        StackPane judgeArea=new StackPane(judges);
        VBox root=new VBox(8,bar,hero,pen,judgeArea,actions);root.setMinSize(0,0);
        if(match>=0){int next=-1;for(int i=0;i<3;i++)if(i!=match&&bracket.ready(i)&&bracket.result(i)==null){next=i;break;}if(next>=0){Label upcoming=label("Следующий:  "+bracket.participant(next,true).name()+" — "+bracket.participant(next,false).name(),"muted");upcoming.setTextOverrun(OverrunStyle.ELLIPSIS);upcoming.setMaxWidth(Double.MAX_VALUE);upcoming.setMinWidth(0);root.getChildren().add(upcoming);}}
        root.getChildren().add(journal);
        root.setMinHeight(Region.USE_PREF_SIZE);
        ScrollPane viewport=new ScrollPane(root);viewport.setFitToWidth(true);viewport.setFitToHeight(true);viewport.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);viewport.getStyleClass().add("ref-match-scroll");return viewport;
    }
    private VBox corner(MarqueeText name,MarqueeText club,Label score,String css){
        StackPane number=new StackPane(score);number.setMinHeight(70);VBox.setVgrow(number,Priority.ALWAYS);VBox box=new VBox(3,name,club,number);box.getStyleClass().addAll("ref-corner",css);box.setAlignment(Pos.TOP_CENTER);box.setMinWidth(0);return box;
    }
    private void finish(){
        engine.pause();refresh();Snapshot s=engine.snapshot();
        List<Outcome> choices=new ArrayList<>(List.of(Outcome.RED_WIN,Outcome.BLUE_WIN,Outcome.RED_DISQUALIFIED,Outcome.BLUE_DISQUALIFIED));if(match<0&&(official==null||officialRound))choices.add(Outcome.DRAW);
        // Use explicit radio labels via a ComboBox dialog, not enum identifiers.
        Dialog<ButtonType> selection=dialog("Завершить бой");ComboBox<Outcome> combo=new ComboBox<>();combo.getItems().setAll(choices);combo.setConverter(new javafx.util.StringConverter<>(){@Override public String toString(Outcome o){return o==null?"":outcomeText(o,s);}@Override public Outcome fromString(String value){return null;}});combo.setMaxWidth(Double.MAX_VALUE);
        if(s.redVotes()!=s.blueVotes())combo.setValue(s.redVotes()>s.blueVotes()?Outcome.RED_WIN:Outcome.BLUE_WIN);else if(match<0&&(official==null||officialRound))combo.setValue(Outcome.DRAW);
        TextArea why=new TextArea();why.setPromptText("Причина решения");why.setPrefRowCount(2);
        java.util.function.Predicate<Outcome> needsReason=o->official!=null&&o!=null&&(o==Outcome.RED_DISQUALIFIED||o==Outcome.BLUE_DISQUALIFIED||o!=(s.redVotes()>s.blueVotes()?Outcome.RED_WIN:s.redVotes()<s.blueVotes()?Outcome.BLUE_WIN:Outcome.DRAW));
        Runnable reasonVisibility=()->{why.setVisible(needsReason.test(combo.getValue()));why.setManaged(why.isVisible());StyledDialogs.resize(selection);};combo.valueProperty().addListener((o,a,b)->reasonVisibility.run());reasonVisibility.run();
        VBox finishContent=new VBox(10,label(s.redVotes()+" : "+s.blueVotes(),"section-title"),combo,why);finishContent.setMinHeight(Region.USE_PREF_SIZE);why.setMinHeight(85);selection.getDialogPane().setContent(finishContent);selection.setResizable(true);selection.setOnShown(e->StyledDialogs.resize(selection));Button ok=(Button)selection.getDialogPane().lookupButton(ButtonType.OK);ok.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(()->combo.getValue()==null||needsReason.test(combo.getValue())&&why.getText().isBlank(),combo.valueProperty(),why.textProperty()));
        if(!accepted(selection))return;Outcome outcome=combo.getValue();if(official!=null){
            // The server registered the original red/blue entries at start.
            // Map the physical colors back to those entries before sending the verdict and votes.
            official.finish(officialSwapped?outcome.opposite():outcome,officialSwapped?s.swapped():s,
                    why.getText().strip(),this::officialCommitted);return;
        }engine.finish(outcome);Snapshot end=engine.snapshot();String score=end.redVotes()+":"+end.blueVotes();
        if(match>=0)bracket.finish(match,outcome,score);else freeResults.add(end.red().name()+" — "+end.blue().name()+" · "+score+" · "+resultText(end));
        refresh();renderScreen(match>=0?Screen.BRACKET:Screen.FREE);
    }
    private void officialCommitted(){officialSwapped=false;official=null;engine=null;timer=null;scoreboard.idle();renderScreen(Screen.BRACKET);}
    private void editTime(){
        if(engine==null||engine.snapshot().finished())return;
        engine.pause();refresh();Dialog<ButtonType>d=dialog("Изменить время");
        int remaining=engine.snapshot().remaining();
        Spinner<Integer> min=spinner(0,Config.MAX_SECONDS/60,remaining/60),sec=spinner(0,59,remaining%60);
        GridPane grid=formGrid();grid.addRow(0,label("Минуты"),min);grid.addRow(1,label("Секунды"),sec);
        d.getDialogPane().setContent(grid);
        var ok=d.getDialogPane().lookupButton(ButtonType.OK);
        ok.addEventFilter(javafx.event.ActionEvent.ACTION,e->{
            if(number(min)*60+number(sec)>Config.MAX_SECONDS){e.consume();error("Максимум 60 минут");}
        });
        if(accepted(d)){
            engine.setRemainingSeconds(number(min)*60+number(sec));acceptAfter=System.nanoTime();refresh();
        }
    }
    private void editActiveConfig(){
        if(engine==null||engine.snapshot().finished())return;
        engine.pause();refresh();Snapshot s=engine.snapshot();
        int minRounds=s.round(),maxRounds=s.phase()==Phase.EXTRA?minRounds:Config.MAX_ROUNDS;
        var cfg=configDialog(s.config(),minRounds,maxRounds);
        if(cfg.isEmpty())return;
        try{
            engine.configure(cfg.get());
            if(official==null){if(match>=0)bracketConfig=cfg.get();else freeConfig=cfg.get();}
            acceptAfter=System.nanoTime();refresh();
        }catch(IllegalArgumentException ex){error(ex.getMessage());}
    }
    private Optional<Config> configDialog(Config config){return configDialog(config,1,Config.MAX_ROUNDS);}
    private Optional<Config> configDialog(Config config,int minRounds,int maxRounds){
        Dialog<ButtonType>d=dialog("Настройки боя");
        Spinner<Integer> rounds=spinner(minRounds,maxRounds,config.rounds()),duration=spinner(1,Config.MAX_SECONDS,config.roundSeconds()),
                rest=spinner(0,Config.MAX_SECONDS,config.breakSeconds()),extra=spinner(1,Config.MAX_SECONDS,config.extraSeconds());
        GridPane g=formGrid();g.addRow(0,label("Количество раундов"),rounds);g.addRow(1,label("Раунд, с"),duration);
        g.addRow(2,label("Перерыв, с"),rest);g.addRow(3,label("Доп. раунд, с"),extra);
        d.getDialogPane().setContent(g);
        return accepted(d)?Optional.of(new Config(number(rounds),number(duration),number(rest),number(extra))):Optional.empty();
    }
    private void refresh(){
        refreshHardware();
        if(engine==null){matchNav.setDisable(!managed);freeNav.setDisable(tulView!=null);display.setDisable(false);return;}
        Snapshot s=engine.snapshot();matchNav.setDisable(!managed&&s.finished());freeNav.setDisable(hasOfficial());display.setDisable(false);if(!s.finished()||current==Screen.MATCH)scoreboard.update(s);else scoreboard.idle();if(current!=Screen.MATCH||timer==null)return;
        context.setText(official!=null?officialContext:match<0?"Свободный поединок":"Бой "+(24+match)+" · "+(match==2?"Финал":"Полуфинал"));
        redName.setText(s.red().name());blueName.setText(s.blue().name());redClub.setText(s.red().club());blueClub.setText(s.blue().club());redTotal.setText(""+s.redVotes());blueTotal.setText(""+s.blueVotes());timer.setText(format(s.remaining()));phase.setText(phase(s));
        start.setText(s.running()?"Ⅱ  Пауза":"▶  Старт");start.setDisable(s.finished()||s.remaining()==0);advance.setDisable(s.finished()||s.remaining()==0&&s.phase()!=Phase.BREAK&&!(s.phase()==Phase.ROUND&&s.round()<s.config().rounds()));timeEdit.setDisable(s.finished());finish.setDisable(s.finished());restart.setDisable(s.finished());swap.setDisable(s.finished());settings.setDisable(s.finished());extra.setDisable(s.finished()||s.running()||s.remaining()>0||s.phase()==Phase.BREAK||(s.phase()==Phase.ROUND&&s.round()<s.config().rounds()));
        sim.setText(simulation?"Симуляция ✓":"Симуляция");
        int[][] counts={{s.redRemarks(),s.blueRemarks()},{s.redWarnings(),s.blueWarnings()}};
        for(int i=0;i<2;i++)for(int j=0;j<2;j++){sanctions[i][j].setText(""+counts[i][j]);sanctions[i][j].setDisable(s.finished());minus[i][j].setDisable(s.finished()||counts[i][j]==0);}
        for(int i=0;i<4;i++){
            JudgeScore j=s.judges().get(i);judgeScores[i][0].setText(""+j.red());judgeScores[i][1].setText(""+j.blue());for(int side=0;side<2;side++) {
                Button value=judgeScores[i][side];
                // The simulator can also demonstrate feedback without scoring outside an active round.
                value.setDisable(!simulation);
                long until=pulseUntil[i][side];
                setClass(value,side==0?"ref-press-red":"ref-press-blue",until!=0&&System.nanoTime()-until<0);
            }
            boolean redLead=j.red()>j.blue(),blueLead=j.blue()>j.red();
            setClass(judgeCards[i],"ref-lead-red",redLead);setClass(judgeCards[i],"ref-lead-blue",blueLead);
        }
        if(renderedEvents!=s.events().size()){
            renderedEvents=s.events().size();logRows.getChildren().clear();((TitledPane)logRows.getProperties().get("journal")).setText("Журнал · "+renderedEvents);
            for(Event e:s.events().reversed().stream().limit(100).toList()){Label entry=label(e.text(),e.corner()==Corner.RED?"ref-red":"ref-blue");HBox row=new HBox(12,label(format(e.secondsRemaining()),"muted"),entry);logRows.getChildren().add(row);}
        }
    }
    private static void setClass(Node node,String css,boolean enabled){if(enabled&&!node.getStyleClass().contains(css))node.getStyleClass().add(css);else if(!enabled)node.getStyleClass().remove(css);}
    static String format(int s){return "%02d:%02d".formatted(s/60,s%60);}
    static String phase(Snapshot s){return switch(s.phase()){case ROUND->"Раунд "+s.round()+" / "+s.config().rounds();case BREAK->"Перерыв";case EXTRA->"Доп. раунд "+s.extra();};}
    static String outcomeText(Outcome o,Snapshot s){return switch(o){case RED_WIN->"Победа: "+s.red().name();case BLUE_WIN->"Победа: "+s.blue().name();case DRAW->"Ничья";case RED_DISQUALIFIED->"Дисквалификация: "+s.red().name();case BLUE_DISQUALIFIED->"Дисквалификация: "+s.blue().name();};}
    static String resultText(Snapshot s){return s.outcome()==null?"":outcomeText(s.outcome(),s);}
    private static GridPane threeColumns(double a,double b,double c){GridPane grid=new GridPane();for(double n:new double[]{a,b,c}){ColumnConstraints col=new ColumnConstraints();col.setPercentWidth(n);col.setMinWidth(0);col.setHgrow(Priority.ALWAYS);grid.getColumnConstraints().add(col);}return grid;}
    private static Label label(String text,String... styles){Label l=new Label(text);l.getStyleClass().addAll(styles);return l;}
    private static Button button(String text,Runnable action){Button b=new Button(text);b.setFocusTraversable(false);b.getStyleClass().add("quiet-button");b.setOnAction(e->action.run());return b;}
    private static Region spacer(){Region r=new Region();HBox.setHgrow(r,Priority.ALWAYS);return r;}
    private static TextField field(String text,String prompt){TextField f=new TextField(text);f.setPromptText(prompt);f.setMaxWidth(Double.MAX_VALUE);return f;}
    private static GridPane formGrid(){GridPane g=new GridPane();g.setHgap(10);g.setVgap(9);return g;}
    private static Spinner<Integer> spinner(int min,int max,int value){
        Spinner<Integer>s=new Spinner<>(min,max,value);s.setPrefWidth(110);s.setEditable(true);
        var converter=new javafx.util.StringConverter<Integer>(){
            @Override public String toString(Integer n){return n==null?"":n.toString();}
            @Override public Integer fromString(String input){
                if(input==null||input.isBlank())return s.getValue();
                try{return Math.max(min,Math.min(max,Integer.parseInt(input)));}
                catch(NumberFormatException ex){return s.getValue();}
            }
        };
        s.getValueFactory().setConverter(converter);
        s.getEditor().setTextFormatter(new TextFormatter<String>(change->{
            String input=change.getControlNewText();
            return input.matches("[0-9]{0,4}")?change:null;
        }));
        s.getEditor().focusedProperty().addListener((o,old,focused)->{
            if(!focused){s.commitValue();s.getEditor().setText(converter.toString(s.getValue()));}
        });
        return s;
    }
    private static int number(Spinner<Integer> spinner){
        spinner.commitValue();return spinner.getValue();
    }
    private void styleDialog(Dialog<?> d) {
        DialogPane pane=d.getDialogPane();
        pane.getStylesheets().setAll(getScene().getStylesheets());
        pane.getStyleClass().add("cus-dialog");
        if(getScene().getRoot().getStyleClass().contains("dark"))pane.getStyleClass().add("dark");
        pane.setGraphic(null);
        for(ButtonType type:pane.getButtonTypes()) {
            if(pane.lookupButton(type) instanceof Button b) {
                boolean ok=type==ButtonType.OK;
                b.setText(ok?"Подтвердить":type==ButtonType.CANCEL?"Отмена":type.getText());
                b.getStyleClass().add(ok?"primary-button":"quiet-button");
            }
        }
    }
    private Dialog<ButtonType> dialog(String title){Dialog<ButtonType>d=new Dialog<>();d.setTitle(title);d.initOwner(getScene().getWindow());d.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);styleDialog(d);return d;}
    private boolean accepted(Dialog<ButtonType>d){return d.showAndWait().filter(ButtonType.OK::equals).isPresent();}
    private boolean confirm(String title,String message){Alert a=new Alert(Alert.AlertType.CONFIRMATION,message,ButtonType.OK,ButtonType.CANCEL);a.setTitle(title);a.setHeaderText(null);a.initOwner(getScene().getWindow());styleDialog(a);return a.showAndWait().filter(ButtonType.OK::equals).isPresent();}
    private void error(String text){Alert a=new Alert(Alert.AlertType.ERROR,text,ButtonType.OK);a.setTitle("Ошибка");a.setHeaderText(null);a.initOwner(getScene().getWindow());styleDialog(a);((Button)a.getDialogPane().lookupButton(ButtonType.OK)).setText("Закрыть");a.showAndWait();}
}

