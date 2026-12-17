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
    private Map<String,String> codes=Map.of();
    private UUID activeBracket,activeMatch,activeAttempt;
    public MatWorkspace(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,UUID mat,String name,Runnable logout){this(api,dark,busy,expired,mat,name,"Выйти",logout);}
    public MatWorkspace(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,UUID mat,String name,String exitLabel,Runnable exitAction){
        super(api,dark,busy,expired);this.mat=mat;setPadding(new Insets(10));setSpacing(5);
        referee=new RefereeView(name);
        queue=new BracketsPage(api,dark,busy,expired,false,null,mat);
        queue.onFight(this::openFight);referee.setQueueView(queue);
        Button exit=button(exitLabel,false,()->{if(exitLabel.equals("Выйти")){if(canLeave())exitAction.run();}else exitAction.run();});
        Button refresh=button("Обновить связь",false,this::reload);
        referee.addWorkspaceControls(refresh,exit);getChildren().addAll(referee,notice);VBox.setVgrow(referee,Priority.ALWAYS);
    }
    @Override public void reload(){
        run(()->api.disciplines(),ds->{var next=new HashMap<String,String>();ds.forEach(d->next.put(t(d,"id"),t(d,"code")));codes=Map.copyOf(next);fresh=true;message("");queue.reload();},false);
    }
    private void openFight(JsonNode payload){
        if(busy||!fresh)return;
        var detail=payload.path("detail");var header=detail.path("bracket");var m=payload.path("match");
        UUID bracket=id(header),match=id(m);
        if(referee.hasOfficial()){message("Завершите или отмените открытый бой на вкладке «Бой».");return;}
        if(!mat.equals(uuid(header,"matId"))){message("Пулька уже не назначена на этот доянг.");return;}
        if(!"SPARRING".equals(codes.get(t(header,"disciplineId")))){message("Экран судейских пультов предназначен для массоги. Проведение туль пока не подключено.");return;}
        if(!List.of("READY","IN_PROGRESS").contains(t(m,"status")))return;
        var athletes=BracketCanvas.athletes(detail);
        JsonNode r=athletes.get(t(m,"redEntryId")),b=athletes.get(t(m,"blueEntryId"));
        if(r==null||b==null){message("Состав боя изменился. Обновите пульку.");return;}
        Config config;
        try{config=config(detail.path("categoryParameters").path("boutParameters"));}
        catch(IllegalArgumentException ex){message("Регламент боя не поддерживается текущим таймером. Проверьте длительности и количество раундов.");return;}
        if(!referee.readyForOfficial())return;
        var input=Map.of("redEntryId",t(m,"redEntryId"),"blueEntryId",t(m,"blueEntryId"),"parameters",Map.of("roundCount",config.rounds(),"roundDurationSeconds",config.roundSeconds(),"breakDurationSeconds",config.breakSeconds(),"extraRoundDurationSeconds",config.extraSeconds()));
        boolean recover=t(m,"status").equals("IN_PROGRESS");
        if(recover&&!ask("Бой уже открыт","На сервере есть незавершённая попытка. Локальный счёт и таймер не восстанавливаются. Отменить эту попытку и начать заново?","Начать заново"))return;
        run(()->{
            CompletableFuture<JsonNode> start;
            if(recover)start=api.attempts(bracket,match).thenCompose(attempts->{
                var old=attempts.stream().filter(a->t(a,"status").equals("IN_PROGRESS")).findFirst().orElseThrow(()->new IllegalArgumentException("Попытка уже изменена. Обновите пульку."));
                return api.cancelAttempt(bracket,match,id(old)).thenCompose(v->api.start(bracket,match,input));
            });else start=api.start(bracket,match,input);
            return start;
        },attempt->{
            activeBracket=bracket;activeMatch=match;activeAttempt=id(attempt);
            referee.beginOfficial(new Participant(fio(r),club(r)),new Participant(fio(b),club(b)),config,
                "Пулька №"+t(header,"number")+" · Бой №"+t(m,"number"),t(header,"format").equals("ROUND"),
                new RefereeView.OfficialActions(){
                    @Override public void finish(Outcome outcome,Snapshot snapshot,String reason,Runnable committed){finishOfficial(outcome,snapshot,reason,committed);}
                    @Override public void cancel(Runnable committed){cancelOfficial(committed);}
                });
            message("");
        },true);
    }
    private static String club(JsonNode p){String c=t(p,"clubName"),coach=t(p,"coachName");return coach.isBlank()?c:c+" · "+coach;}
    static Config config(JsonNode node){
        if(!node.isObject())return Config.defaults();
        Config defaults=Config.defaults();
        return new Config(node.path("roundCount").asInt(defaults.rounds()),node.path("roundDurationSeconds").asInt(defaults.roundSeconds()),
            node.path("breakDurationSeconds").asInt(defaults.breakSeconds()),defaults.extraSeconds());
    }
    static Map<String,Object> submission(Outcome chosen,Snapshot snapshot,String reason){
        int red=snapshot.redVotes(),blue=snapshot.blueVotes();
        String outcome=switch(chosen){case RED_WIN,BLUE_DISQUALIFIED->"RED_WIN";case BLUE_WIN,RED_DISQUALIFIED->"BLUE_WIN";case DRAW->"DRAW";};
        String voted=red>blue?"RED_WIN":blue>red?"BLUE_WIN":"DRAW";
        String decision="JUDGES";List<Map<String,Object>> judges=new ArrayList<>();
        if(chosen==Outcome.RED_DISQUALIFIED||chosen==Outcome.BLUE_DISQUALIFIED){decision="DISQUALIFICATION";red=outcome.equals("RED_WIN")?4:0;blue=4-red;}
        else if(!voted.equals(outcome)){decision="MANUAL_DECISION";}
        else for(int i=0;i<snapshot.judges().size();i++){
            var j=snapshot.judges().get(i);Map<String,Object> judge=new LinkedHashMap<>();
            judge.put("judgeNumber",i+1);judge.put("vote",j.red()>j.blue()?"RED":j.red()<j.blue()?"BLUE":"DRAW");
            // API permits votes without raw points, but it does not permit negative effective scores.
            if(j.red()>=0&&j.blue()>=0){judge.put("redPoints",j.red());judge.put("bluePoints",j.blue());}judges.add(judge);
        }
        if(!decision.equals("JUDGES")&&(reason==null||reason.isBlank()))throw new IllegalArgumentException("Укажите причину решения.");
        Map<String,Object> body=new LinkedHashMap<>();body.put("outcome",outcome);body.put("redScore",red);body.put("blueScore",blue);body.put("decisionType",decision);body.put("fought",true);body.put("comment",reason==null||reason.isBlank()?null:reason);body.put("judges",judges);return body;
    }
    private void finishOfficial(Outcome outcome,Snapshot snapshot,String reason,Runnable committed){
        if(activeAttempt==null||busy)return;
        Map<String,Object> body;
        try{body=submission(outcome,snapshot,reason);}catch(IllegalArgumentException e){message(e.getMessage());return;}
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
        activeAttempt=null;activeBracket=null;activeMatch=null;committed.run();queue.reload();message(msg);
    }
    @Override public void poll(){super.poll();queue.poll();}
    @Override public boolean canLeave(){return super.canLeave()&&queue.canLeave()&&referee.canExitManaged();}
    @Override public void dispose(){super.dispose();queue.dispose();referee.dispose();}
    @Override protected void actions(){if(!fresh&&referee!=null)referee.pauseForNavigation();}
}
