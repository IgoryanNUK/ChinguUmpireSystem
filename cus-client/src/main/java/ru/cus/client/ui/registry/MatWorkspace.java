package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import ru.cus.client.api.CategoryClient;
import ru.cus.client.ui.referee.RefereeView;
import ru.cus.scoring.FightEngine.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.ui.registry.CategoryForms.uuid;

/** The mat's one scoring engine/hardware connection. Only official attempts are sent to the server. */
public final class MatWorkspace extends CategoryPage {
    private final UUID mat;
    private final RefereeView referee;
    private final BracketsPage queue;
    private final MatFightQueue schedule;
    private boolean schedulePolling;private long schedulePoll,scheduleVersion;private JsonNode initialFight;
    private Map<String,String> codes=Map.of();
    private UUID activeBracket,activeMatch,activeAttempt;
    public MatWorkspace(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,UUID mat,String name,Runnable logout){this(api,dark,busy,expired,mat,name,"Выйти",logout,new LocalFightOrder());}
    public MatWorkspace(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,UUID mat,String name,String exitLabel,Runnable exitAction){
        this(api,dark,busy,expired,mat,name,exitLabel,exitAction,new LocalFightOrder());
    }
    public MatWorkspace(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,UUID mat,String name,String exitLabel,Runnable exitAction,LocalFightOrder localOrder){
        super(api,dark,busy,expired);this.mat=mat;setPadding(new Insets(10));setSpacing(5);
        referee=new RefereeView(name);
        queue=new BracketsPage(api,dark,busy,expired,false,null,mat);
        queue.onFight(this::openFight);queue.onNextFight(this::markNext);referee.setQueueView(queue);
        schedule=new MatFightQueue(this::refreshSchedule, this::openScheduled,this::reorderFights,localOrder);referee.setFightQueue(schedule);
        Button exit=button(exitLabel,false,()->{if(exitLabel.equals("Выйти")){if(canLeave())exitAction.run();}else exitAction.run();});
        Button refresh=button("⟳",false,this::reload);refresh.setTooltip(new javafx.scene.control.Tooltip("Обновить связь и очередь"));
        referee.addWorkspaceControls(refresh);referee.addWorkspaceExit(exit);getChildren().addAll(referee,notice);VBox.setVgrow(referee,Priority.ALWAYS);
    }
    @Override public void reload(){
        run(()->api.disciplines(),ds->{var next=new HashMap<String,String>();ds.forEach(d->next.put(t(d,"id"),t(d,"code")));codes=Map.copyOf(next);fresh=true;message("");queue.reload();refreshSchedule();if(initialFight!=null){JsonNode payload=initialFight;initialFight=null;openFight(payload);}},false);
    }
    public void openAfterReload(JsonNode payload){initialFight=payload;}
    private void refreshSchedule(){
        if(disposed||schedulePolling)return;schedulePolling=true;schedulePoll=System.currentTimeMillis();long version=scheduleVersion;
        api.fightQueue(mat).whenComplete((value,error)->javafx.application.Platform.runLater(()->{
            schedulePolling=false;if(disposed)return;if(version!=scheduleVersion){refreshSchedule();return;}
            if(error!=null){message("Не удалось обновить очередь боёв.");return;}
            schedule.apply(value);queue.setNextMatch(uuid(value,"nextMatchId"));
            if(activeAttempt!=null&&!busy&&CategoryClient.nodes(value.path("fights")).stream().noneMatch(f->Objects.equals(activeMatch,id(f.path("match")))&&"IN_PROGRESS".equals(t(f.path("match"),"status"))&&(!f.has("runningAttemptId")||Objects.equals(activeAttempt,uuid(f,"runningAttemptId"))))){
                UUID previous=activeBracket;activeAttempt=null;activeBracket=null;activeMatch=null;referee.remoteClosed();queue.reloadSelecting(previous);message("Бой закрыт или отменён с другого рабочего места.");
            }
            referee.setPreparation(schedule.prepared(activeMatch));
        }));
    }
    private void markNext(UUID match){if(busy||!fresh)return;scheduleVersion++;run(()->api.nextFight(mat,match).thenCompose(v->api.fightQueue(mat)),v->{schedule.apply(v);queue.setNextMatch(uuid(v,"nextMatchId"));referee.setPreparation(schedule.prepared(activeMatch));},true);}
    private void reorderFights(List<UUID> order){
        if(disposed||busy||!fresh)return;
        if(!schedule.reorder(order)){message("Список готовых боёв изменился. Перетащите бой повторно.");return;}
        referee.setPreparation(schedule.prepared(activeMatch));message("");
    }
    private void openScheduled(JsonNode item){
        if(!fresh||busy)return;UUID bracket=id(item.path("bracket")),match=id(item.path("match"));
        run(()->api.bracket(bracket),v->{var m=CategoryClient.nodes(v.path("matches")).stream().filter(x->id(x).equals(match)).findFirst().orElse(null);if(m==null){message("Бой больше не доступен.");refreshSchedule();return;}var payload=com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();payload.set("detail",v);payload.set("match",m);openFight(payload);},false);
    }
    private void openFight(JsonNode payload){
        if(busy||!fresh)return;
        if(api.role()==ru.cus.client.api.AuthClient.Role.ARBITER){openFight(payload,false);return;}
        run(()->api.mat(mat),m->{
            boolean connected=m.path("controllerConnected").asBoolean();
            if(!connected||ask("Управление доянгом","На доянге есть управляющий сеанс. Если это другой арбитр, его сеанс будет завершён. Перейти к проведению боя?","Продолжить"))openFight(payload,connected);
        },false);
    }
    private void openFight(JsonNode payload,boolean takeover){
        if(busy||!fresh)return;
        var detail=payload.path("detail");var header=detail.path("bracket");var m=payload.path("match");
        UUID bracket=id(header),match=id(m);
        if(referee.hasOfficial()){message("Завершите или отмените открытый бой на вкладке «Бой».");return;}
        if(!mat.equals(uuid(header,"matId"))){message("Пулька уже не назначена на этот доянг.");return;}
        String code=codes.get(t(header,"disciplineId"));boolean tul="TUL".equals(code);if(!tul&&!"SPARRING".equals(code)){message("Дисциплина не поддерживается.");return;}
        if(!List.of("READY","IN_PROGRESS").contains(t(m,"status")))return;
        var athletes=BracketCanvas.athletes(detail);
        JsonNode r=athletes.get(t(m,"redEntryId")),b=athletes.get(t(m,"blueEntryId"));
        if(r==null||b==null){message("Состав боя изменился. Обновите пульку.");return;}
        Config config;
        try{config=tul?Config.defaults():config(detail.path("categoryParameters").path("boutParameters"));}
        catch(IllegalArgumentException ex){message("Регламент боя не поддерживается текущим таймером. Проверьте длительности и количество раундов.");return;}
        if(!referee.readyForOfficial())return;
        var input=Map.of("redEntryId",t(m,"redEntryId"),"blueEntryId",t(m,"blueEntryId"),"parameters",tul?Map.of("discipline","TUL","judgeCount",5):Map.of("roundCount",config.rounds(),"roundDurationSeconds",config.roundSeconds(),"breakDurationSeconds",config.breakSeconds(),"extraRoundDurationSeconds",config.extraSeconds()));
        boolean recover=t(m,"status").equals("IN_PROGRESS");
        // Read the exact running attempt before asking for confirmation. Recovery
        // must never cancel a different bout attempt created during the dialog.
        Consumer<UUID> launch=expected->run(()->{
            CompletableFuture<?> control=takeover?api.takeMatControl(mat):CompletableFuture.completedFuture(null);
            if(recover)return control.thenCompose(c->api.recoverFight(bracket,match,expected)).thenCompose(v->api.start(bracket,match,input));
            return control.thenCompose(c->api.start(bracket,match,input));
        },attempt->{
            activeBracket=bracket;activeMatch=match;activeAttempt=id(attempt);scheduleVersion++;
            String caption=t(header,"categoryName");
            if(tul)referee.beginTul(new Participant(fio(r),club(r)),new Participant(fio(b),club(b)),caption,new ru.cus.client.ui.referee.ScoreboardWindow.Prepared(caption,fio(r),fio(b),t(r,"clubName"),t(b,"clubName")),this::finishTul,()->cancelOfficial(referee::tulCommitted));
            else referee.beginOfficial(new Participant(fio(r),club(r)),new Participant(fio(b),club(b)),config,
                caption,t(header,"format").equals("ROUND"),
                new RefereeView.OfficialActions(){
                    @Override public void finish(Outcome outcome,Snapshot snapshot,String reason,Runnable committed){finishOfficial(outcome,snapshot,reason,committed);}
                    @Override public void cancel(Runnable committed){cancelOfficial(committed);}
                });
            referee.setPreparation(schedule.prepared(activeMatch));refreshSchedule();message("");
        },true);
        if(recover)run(()->api.attempts(bracket,match),attempts->{
            UUID expected=attempts.stream().filter(a->"IN_PROGRESS".equals(t(a,"status"))).map(RegistryUi::id).findFirst().orElse(null);
            if(ask("Бой уже открыт","На сервере есть незавершённая попытка. Локальный счёт и таймер не восстанавливаются. Отменить эту попытку и начать заново?","Начать заново"))launch.accept(expected);
        },false);
        else launch.accept(null);
    }
    private static String club(JsonNode p){String c=t(p,"clubName"),coach=t(p,"coachName");return coach.isBlank()?c:c+" · "+coach;}
    static Config config(JsonNode node){
        if(!node.isObject())return Config.defaults();
        Config defaults=Config.defaults();
        return new Config(node.path("roundCount").asInt(defaults.rounds()),node.path("roundDurationSeconds").asInt(defaults.roundSeconds()),
            node.path("breakDurationSeconds").asInt(defaults.breakSeconds()),defaults.extraSeconds());
    }
    static Map<String,Object> submission(Outcome chosen,Snapshot snapshot,String reason){return FightSubmission.submission(chosen,snapshot,reason);}
    static Map<String,Object> tulSubmission(int red,int blue){return FightSubmission.tulSubmission(red,blue);}
    private void finishTul(int red,int blue){
        if(activeAttempt==null||busy)return;
        try{submitResult(tulSubmission(red,blue),referee::tulCommitted);}catch(IllegalArgumentException ex){message(ex.getMessage());}
    }
    private void finishOfficial(Outcome outcome,Snapshot snapshot,String reason,Runnable committed){
        if(activeAttempt==null||busy)return;
        Map<String,Object> body;
        try{body=submission(outcome,snapshot,reason);}catch(IllegalArgumentException e){message(e.getMessage());return;}
        submitResult(body,committed);
    }
    private void submitResult(Map<String,Object> body,Runnable committed){
        UUID bracket=activeBracket,match=activeMatch,attempt=activeAttempt;
        run(()->api.finish(bracket,match,attempt,body).exceptionallyCompose(error->
            api.attempts(bracket,match).thenCompose(history->history.stream().filter(a->attempt.equals(id(a))&&a.path("accepted").asBoolean()
                &&Objects.equals(t(a.path("result"),"outcome"),body.get("outcome"))
                &&a.path("result").path("redScore").asInt(-1)==(int)body.get("redScore")&&a.path("result").path("blueScore").asInt(-1)==(int)body.get("blueScore"))
                .findFirst().map(CompletableFuture::completedFuture).orElseGet(()->CompletableFuture.failedFuture(error)))),
            v->complete(committed,"Результат сохранён."),true);
    }
    private void cancelOfficial(Runnable committed){
        if(activeAttempt==null||busy)return;UUID bracket=activeBracket,match=activeMatch,attempt=activeAttempt;
        run(()->api.cancelAttempt(bracket,match,attempt).exceptionallyCompose(error->api.attempts(bracket,match).thenCompose(history->history.stream()
            .filter(a->attempt.equals(id(a))&&t(a,"status").equals("CANCELLED")).findFirst().map(CompletableFuture::completedFuture).orElseGet(()->CompletableFuture.failedFuture(error)))),
            v->complete(committed,"Бой отменён."),true);
    }
    private void complete(Runnable committed,String msg){
        UUID previous=activeBracket;activeAttempt=null;activeBracket=null;activeMatch=null;scheduleVersion++;committed.run();queue.reloadSelecting(previous);refreshSchedule();message(msg);
    }
    @Override public void poll(){super.poll();queue.poll();if(System.currentTimeMillis()-schedulePoll>3000)refreshSchedule();}
    @Override public boolean canLeave(){return super.canLeave()&&queue.canLeave()&&referee.canExitManaged();}
    @Override public void dispose(){super.dispose();queue.dispose();referee.dispose();}
    @Override protected void actions(){if(!fresh&&referee!=null)referee.pauseForNavigation();}
}
