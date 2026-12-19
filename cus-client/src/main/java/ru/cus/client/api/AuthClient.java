package ru.cus.client.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ru.cus.client.config.ServerAddress;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static ru.cus.client.api.TournamentModels.*;
import static ru.cus.client.api.AdministrationModels.*;

/** Authentication transport. Tokens are never logged or included in toString(); Windows storage is DPAPI protected. */
public final class AuthClient {
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().proxy(ProxySelector.of(null)).connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    public enum Role { SECRETARY, CHIEF_JUDGE, ARBITER }
    public record Identity(Role role, UUID tournamentId, UUID matId, UUID sessionId, Instant expiresAt) {}
    public static final class Session {
        private final ServerAddress address;
        private final String token;
        private final Role role;
        private Session(ServerAddress address, String token, Role role) { this.address=address; this.token=token; this.role=role; }
        public ServerAddress address() { return address; }
        public Role role() { return role; }
        String token() { return token; }
        @Override public String toString() { return "Session["+role+", "+address.display()+"]"; }
    }
    public record Workspace(Session session, Identity identity, String tournamentName, String matName) {
        public Workspace(Session session,Identity identity,String tournamentName){this(session,identity,tournamentName,null);}
    }
    public static final class Failure extends RuntimeException {
        private final int status;
        private final boolean replaceAllowed;
        Failure(int status, String message, boolean replaceAllowed) { super(message); this.status=status; this.replaceAllowed=replaceAllowed; }
        public int status() { return status; }
        public boolean replaceAllowed() { return replaceAllowed; }
    }
    public CompletableFuture<Workspace> login(ServerAddress address, boolean code, String credential, boolean replace) {
        var payload=json.createObjectNode();
        if (code) { payload.put("code", credential); payload.put("replaceExisting", replace); }
        else payload.put("password", credential);
        return request(address, code ? "/auth/code-login" : "/auth/login", "POST", payload.toString(), null, 200).thenCompose(reply -> {
            String token=required(reply,"token");
            // Server issues an ASCII URL-safe bearer token. No redirects or foreign destinations.
            if (!token.matches("[A-Za-z0-9_-]{20,120}")) throw protocolError();
            Role role=role(reply);
            if (code == (role==Role.SECRETARY)) throw protocolError();
            Session session=new Session(address,token,role);
            return workspace(session).exceptionallyCompose(error -> logout(session).handle((v,ignored) -> (Workspace)null)
                    .thenCompose(v -> CompletableFuture.failedFuture(unwrap(error))));
        });
    }
    public CompletableFuture<Workspace> resume(SessionStore.Saved saved, ServerAddress selected) {
        if (!saved.address().equals(selected) || !Instant.now().isBefore(saved.expiresAt()))
            return CompletableFuture.failedFuture(new Failure(401,"Сеанс завершён. Войдите повторно.",false));
        return workspace(new Session(saved.address(),saved.token(),saved.role()));
    }
    public CompletableFuture<Workspace> workspace(Session session) {
        return request(session.address,"/auth/me","GET",null,session.token,200).thenCompose(reply -> {
            Identity identity = identity(reply);
            if (identity.role()!=session.role || (identity.role()!=Role.SECRETARY && identity.tournamentId()==null) || (identity.role()==Role.ARBITER && identity.matId()==null)) throw protocolError();
            return request(session.address,"/tournaments/active","GET",null,session.token,200).thenCompose(active -> {
                JsonNode tournament=active.get("tournament");
                if (tournament==null) throw protocolError();
                if (tournament.isNull()) {
                    if (identity.tournamentId()!=null) throw new Failure(409,"Соревнования изменились. Войдите повторно.",false);
                    return CompletableFuture.completedFuture(new Workspace(session, identity, null));
                }
                UUID id=uuid(tournament,"id");
                if (!Objects.equals(id,identity.tournamentId())) throw new Failure(409,"Соревнования изменились. Повторите вход.",false);
                String name=required(tournament,"name");
                if(identity.role()!=Role.ARBITER)return CompletableFuture.completedFuture(new Workspace(session,identity,name));
                return request(session.address,path(id)+"/mats/"+identity.matId(),"GET",null,session.token,200).thenApply(n->{
                    Mat mat=mat(n);
                    if(!mat.id().equals(identity.matId())||!mat.enabled())throw protocolError();
                    return new Workspace(session,identity,name,mat.name());
                });
            });
        });
    }
    public CompletableFuture<Void> logout(Session session) {
        return request(session.address,"/auth/logout","POST",null,session.token,204).handle((v,error) -> {
            if (error!=null) { Throwable cause=unwrap(error); if (!(cause instanceof Failure f && f.status()==401)) throw new CompletionException(cause); }
            return null;
        });
    }
    public CompletableFuture<Snapshot> tournaments(Session session) {
        return secretaryRequest(session,"/tournaments","GET",null,200).thenCompose(list -> {
            List<Tournament> items=new ArrayList<>();
            if(!list.isArray()) throw protocolError();
            for(JsonNode node:list) items.add(tournament(node));
            return secretaryRequest(session,"/tournaments/active","GET",null,200).thenCompose(reply -> {
                JsonNode active=reply.get("tournament");
                if(active==null) throw protocolError();
                if(active.isNull()) return CompletableFuture.completedFuture(new Snapshot(items,null,List.of()));
                Tournament current=tournament(active);
                // The active response is authoritative, not the persisted business status.
                items.removeIf(t -> t.id().equals(current.id())); items.addFirst(current);
                return secretaryRequest(session,"/disciplines","GET",null,200).thenApply(d -> {
                    if(!d.isArray()) throw protocolError();
                    List<Discipline> disciplines=new ArrayList<>();
                    for(JsonNode node:d) {
                        if(!node.path("enabled").isBoolean()) throw protocolError();
                        disciplines.add(new Discipline(required(node,"name"),node.path("enabled").asBoolean()));
                    }
                    return new Snapshot(items,current.id(),disciplines);
                });
            });
        });
    }
    public CompletableFuture<Tournament> createTournament(Session session, Draft draft) {
        var payload=json.createObjectNode();
        payload.put("name",draft.name()); payload.put("startDate",draft.startDate().toString());
        payload.put("endDate",draft.endDate().toString()); payload.put("ageReferenceDate",draft.ageReferenceDate().toString());
        payload.put("location",draft.location()); payload.put("description",draft.description());
        if(draft.copyFromId()!=null) payload.put("copyFromId",draft.copyFromId().toString());
        // Create independently of activation; opening another tournament is a separate explicit action.
        payload.put("activate",false);
        return secretaryRequest(session,"/tournaments","POST",payload.toString(),201).thenApply(AuthClient::tournament);
    }
    public CompletableFuture<Tournament> openTournament(Session session,UUID id) {
        return secretaryRequest(session,"/tournaments/"+Objects.requireNonNull(id)+"/open","POST",null,200).thenApply(AuthClient::tournament);
    }
    public CompletableFuture<Void> closeTournament(Session session) {
        return secretaryRequest(session,"/tournaments/close","POST",null,204).thenApply(v -> null);
    }
    public CompletableFuture<List<Tournament>> trash(Session session) {
        return secretaryRequest(session,"/tournaments/trash","GET",null,200).thenApply(list -> {
            List<Tournament> items=new ArrayList<>(); for(JsonNode n:list) items.add(tournament(n)); return List.copyOf(items);
        });
    }
    public CompletableFuture<Void> deleteTournament(Session session,UUID id) {
        return secretaryRequest(session,path(id),"DELETE",null,204).thenApply(v->null);
    }
    public CompletableFuture<Tournament> restoreTournament(Session session,UUID id) {
        return secretaryRequest(session,path(id)+"/restore","POST",null,200).thenApply(AuthClient::tournament);
    }
    public CompletableFuture<Tournament> updateTournament(Session session,UUID id,Draft draft) {
        var payload=json.createObjectNode();
        payload.put("name",draft.name()); payload.put("startDate",draft.startDate().toString());
        payload.put("endDate",draft.endDate().toString()); payload.put("ageReferenceDate",draft.ageReferenceDate().toString());
        payload.put("location",draft.location()); payload.put("description",draft.description());
        return secretaryRequest(session,path(id),"PUT",payload.toString(),200).thenApply(AuthClient::tournament);
    }
    public CompletableFuture<Configuration> configuration(Session session,UUID id) {
        return secretaryRequest(session,path(id)+"/configuration","GET",null,200).thenApply(AuthClient::configuration);
    }
    public CompletableFuture<Configuration> saveConfiguration(Session session,UUID id,ConfigurationInput input) {
        var payload=json.createObjectNode();
        if(input.thirdPlaceMatch()==null) payload.putNull("thirdPlaceMatch"); else payload.put("thirdPlaceMatch",input.thirdPlaceMatch());
        payload.put("resultDetail",input.resultDetail().name());
        var enabled=payload.putObject("enabledDisciplines"); input.enabledDisciplines().forEach((key,value)->enabled.put(key.toString(),value));
        return secretaryRequest(session,path(id)+"/configuration","PUT",payload.toString(),200).thenApply(AuthClient::configuration);
    }
    public CompletableFuture<AccessSnapshot> access(Session session,UUID id) {
        return secretaryRequest(session,path(id)+"/mats","GET",null,200).thenCompose(m -> {
            List<Mat> mats=new ArrayList<>(); for(JsonNode n:m) mats.add(mat(n));
            return secretaryRequest(session,path(id)+"/access-grants","GET",null,200).thenApply(g -> {
                List<Grant> grants=new ArrayList<>(); for(JsonNode n:g) grants.add(grant(n));
                return new AccessSnapshot(mats,grants);
            });
        });
    }
    public CompletableFuture<Void> deleteMat(Session session,UUID id,UUID matId){return secretaryRequest(session,path(id)+"/mats/"+matId,"DELETE",null,204).thenApply(v->null);}
    public CompletableFuture<Mat> saveMat(Session session,UUID id,UUID matId,MatInput input) {
        var payload=json.createObjectNode();payload.put("name",input.name());payload.put("enabled",input.enabled());
        String resource=path(id)+"/mats";
        return secretaryRequest(session,matId==null?resource:resource+"/"+matId,matId==null?"POST":"PUT",payload.toString(),matId==null?201:200).thenApply(AuthClient::mat);
    }
    public CompletableFuture<CreatedGrant> createGrant(Session session,UUID id,GrantInput input) {
        var payload=json.createObjectNode();payload.put("role",input.role().name());
        if(input.matId()!=null) payload.put("matId",input.matId().toString());
        payload.put("label",input.label());payload.put("validHours",input.validHours());
        return secretaryRequest(session,path(id)+"/access-grants","POST",payload.toString(),201)
            .thenApply(n->{try{return new CreatedGrant(grant(n.get("grant")),required(n,"code"));}catch(RuntimeException e){throw protocolError();}});
    }
    public CompletableFuture<Void> revokeGrant(Session session,UUID id,UUID grantId) {
        return secretaryRequest(session,path(id)+"/access-grants/"+Objects.requireNonNull(grantId),"DELETE",null,204).thenApply(v->null);
    }
    private static String path(UUID id) {return "/tournaments/"+Objects.requireNonNull(id);}
    private static Configuration configuration(JsonNode n) {
        try {
            var third=n.get("thirdPlaceMatch"); if(third==null||(!third.isNull()&&!third.isBoolean()))throw protocolError();
            var disciplines=n.get("disciplines");if(disciplines==null||!disciplines.isArray())throw protocolError();
            List<DisciplineOption> items=new ArrayList<>();
            for(JsonNode d:disciplines)items.add(new DisciplineOption(Objects.requireNonNull(uuid(d,"id")),required(d,"code"),required(d,"name"),bool(d,"enabled")));
            return new Configuration(third.isNull()?null:third.asBoolean(),ResultDetail.valueOf(required(n,"resultDetail")),items,bool(n,"ageReferenceEditable"));
        }catch(RuntimeException e){throw protocolError();}
    }
    private static Mat mat(JsonNode n) {
        if(!n.path("number").isIntegralNumber()||n.path("number").asInt()<1)throw protocolError();
        return new Mat(Objects.requireNonNull(uuid(n,"id")),n.path("number").asInt(),required(n,"name"),bool(n,"enabled"),bool(n,"controllerConnected"));
    }
    private static Grant grant(JsonNode n) {
        try {
            Role r=role(n);UUID mat=uuid(n,"matId");
            if(r==Role.SECRETARY||(r==Role.ARBITER)!=(mat!=null))throw protocolError();
            return new Grant(Objects.requireNonNull(uuid(n,"id")),r,mat,required(n,"label"),Objects.requireNonNull(instant(n,"createdAt")),Objects.requireNonNull(instant(n,"expiresAt")),instant(n,"revokedAt"));
        }catch(RuntimeException e){throw protocolError();}
    }
    private static Instant instant(JsonNode n,String key) {
        var v=n.get(key);return v==null||v.isNull()?null:OffsetDateTime.parse(required(n,key)).toInstant();
    }
    private static boolean bool(JsonNode n,String key) {
        if(!n.path(key).isBoolean())throw protocolError();return n.path(key).asBoolean();
    }
    private CompletableFuture<JsonNode> secretaryRequest(Session session,String path,String method,String body,int expected) {
        if(session.role!=Role.SECRETARY) return CompletableFuture.failedFuture(new Failure(403,"Доступно только секретарю.",false));
        return request(session.address,path,method,body,session.token,expected);
    }
    CompletableFuture<JsonNode> registryRequest(Session session, UUID tournamentId, String resource,
                                                 String method, Object body, int expected) {
        return secretaryRequest(session,path(tournamentId)+"/"+resource,method,
                body==null?null:json.valueToTree(body).toString(),expected);
    }
    CompletableFuture<JsonNode> workflowRequest(Session session, UUID tournamentId, String resource,
                                                 String method, Object body, int expected) {
        return request(session.address,path(tournamentId)+"/"+resource,method,
                body==null?null:json.valueToTree(body).toString(),session.token,expected);
    }
    private static Tournament tournament(JsonNode n) {
        try {
            return new Tournament(Objects.requireNonNull(uuid(n,"id")),required(n,"name"),
                LocalDate.parse(required(n,"startDate")),LocalDate.parse(required(n,"endDate")),
                LocalDate.parse(required(n,"ageReferenceDate")),n.path("location").asText(""),
                n.path("description").asText(""),required(n,"status"),required(n,"databaseState"));
        } catch(RuntimeException ex) { throw protocolError(); }
    }
    private CompletableFuture<JsonNode> request(ServerAddress address, String path, String method, String body, String token, int expected) {
        if (!address.configured()) return CompletableFuture.failedFuture(new Failure(0,"Укажите адрес сервера.",false));
        boolean mutation=!method.equals("GET") && path.startsWith("/tournaments");
        int timeout=mutation?90:8;
        HttpRequest.Builder b=HttpRequest.newBuilder(URI.create("http://"+address.display()+"/api/v1"+path)).timeout(Duration.ofSeconds(timeout-2)).header("Accept","application/json");
        if (token!=null) b.header("Authorization","Bearer "+token);
        if (body!=null) b.header("Content-Type","application/json");
        var exchange=http.sendAsync(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(), ignored->new ServerHealthClient.LimitedBody(arrayResponse(path,method)||path.contains("/import/")||path.contains("/totals")||path.contains("/distribution/")||path.contains("/categories/")||path.contains("/brackets/")?8*1024*1024:65536));
        return exchange.copy().orTimeout(timeout,TimeUnit.SECONDS).handle((response,error) -> {
            if (error!=null) { exchange.cancel(true); throw new Failure(0,"Не удалось получить ответ сервера. Проверьте подключение.",false); }
            int status=response.statusCode();
            if (status!=expected) {
                // Commit may reject the entire batch after revalidation. Preserve its row diagnostics.
                if (path.endsWith("/import/commit") && (status==400||status==409)) {
                    try {
                        JsonNode result=json.readTree(response.body());
                        if(result.path("committed").isBoolean()&&!result.path("committed").asBoolean()
                                &&result.path("preview").isObject()) return result;
                    } catch (Exception ignored) {}
                }
                boolean replace=false;
                if (status==409 && path.equals("/auth/code-login")) {
                    try { replace=json.readTree(response.body()).path("message").asText().equals("Role or mat already controlled; confirm replaceExisting"); } catch (Exception ignored) {}
                }
                String message=switch(status) {
                    case 400 -> "Некорректные данные запроса.";
                    case 401 -> path.endsWith("login") ? "Неверный пароль или код. Проверьте данные и срок действия кода." : "Сеанс завершён. Войдите повторно.";
                    case 403 -> "Доступ запрещён или доянг отключён.";
                    case 404 -> "Соревнования не найдены.";
                    case 409 -> replace ? "Эта роль или доянг уже используются. Заменить текущий сеанс?" : "Операция конфликтует с текущим состоянием соревнований или управлением доянгом.";
                    case 429 -> "Слишком много попыток. Повторите через минуту.";
                    default -> "Ошибка сервера (HTTP "+status+").";
                };
                if(status==409 || status==400) {
                    try {
                        message=switch(json.readTree(response.body()).path("message").asText()) {
                            case "Close active tournament before deleting" -> "Сначала закройте соревнования.";
                            case "Age reference date cannot change after athletes have been registered" -> "Нельзя менять дату определения возраста после регистрации участников.";
                            case "Cannot disable discipline with registrations or categories" -> "Нельзя отключить дисциплину с участниками или категориями.";
                            case "Remove or submit assigned brackets before disabling mat" -> "Сначала снимите или сдайте назначенные пульки.";
                            case "Requested tournament is not active" -> "Соревнования уже не открыты. Обновите список.";
                            case "Referenced record is missing or still in use" -> "Запись используется в других данных или связанная запись уже удалена.";
                            case "Athlete has approved category or match history; use withdrawal instead" -> "У спортсмена есть утверждённая категория или история боёв. Вместо удаления установите статус «Снят».";
                            case "Sparring weight is missing" -> "Не указан вес спортсмена для массоги.";
                            case "A category must contain at least two eligible entries before approval" -> "Для утверждения нужны минимум два допущенных участника.";
                            case "Only an empty category can be archived" -> "Архивировать можно только пустую категорию.";
                            case "Category must have a current approved revision" -> "Сначала утвердите актуальный состав категории.";
                            case "Category already has a bracket; cancel it explicitly before drawing again" -> "Пулька уже существует. Отмените старую явно перед повторной жеребьёвкой.";
                            case "An entry is already in another non-cancelled bracket" -> "Спортсмен уже включён в другую действующую пульку.";
                            case "Choose thirdPlaceMatch or set tournament default" -> "Выберите вариант определения бронзы.";
                            case "Only an unstarted READY bracket can be changed at this stage" -> "Позиции спортсменов можно менять только до начала боёв.";
                            case "Category approval changed; cancel and redraw after approval", "Category revision changed; cancel and redraw" -> "Состав устарел. Отмените пульку, утвердите состав и повторите жеребьёвку.";
                            case "Two empty slots in one bout" -> "Обе позиции одной пары не могут быть свободными.";
                            case "Positions must contain exactly the original entries and BYEs" -> "Позиции должны содержать исходный состав и свободные места.";
                            case "Bracket is not editable" -> "Пулька больше недоступна для изменения.";
                            case "Provide every match number exactly once" -> "Порядок должен включать все бои ровно один раз.";
                            case "Finish or cancel running match before moving bracket" -> "Сначала завершите или отмените активный бой.";
                            case "Queue changed or invalid; provide every current bracket ID exactly once" -> "Очередь изменилась. Обновите её перед перестановкой.";
                            case "Mat is disabled" -> "Доянг отключён.";
                            case "Next match must be ready on this mat" -> "Следующим можно отметить только готовый бой этого доянга.";
                            case "Mat already controlled; explicitly take control before changing bouts" -> "Доянг управляется другим сеансом. Повторно откройте бой и подтвердите переход управления.";
                            case "Another match is running in this bracket", "Another match is running on this mat" -> "На доянге уже есть незавершённый бой. Откройте его и начните заново либо снимите с боя в распределении.";
                            case "Match is not READY" -> "Бой уже изменился. Обновите сетку или откройте незавершённую попытку.";
                            case "Attempt is not running", "Only running attempts can be cancelled" -> "Попытка уже завершена или отменена. Обновите данные.";
                            case "Running match changed; refresh" -> "Активная попытка уже изменилась. Обновите данные.";
                            case "Accepted result must not be cancelled" -> "Принятый результат защищён; используйте исправление или повтор.";
                            case "Tul requires five flags and a winner","Tul requires five individual flags" -> "Сумма голосов в туль должна быть равна пяти; ничья невозможна.";
                            case "Provide valid judge votes for discipline" -> "Количество голосов не соответствует дисциплине.";
                            case "Cancel dependent running attempt first" -> "Сначала отмените зависимый активный бой.";
                            case "Bracket is closed; reopen submitted bracket explicitly" -> "Пулька закрыта. Сданную пульку можно открыть только явным переоткрытием.";
                            case "Only a completed assigned bracket can be submitted" -> "Сдать можно только завершённую назначенную пульку.";
                            case "Record already exists" -> "Такая запись уже существует.";
                            case "Import rolled back: data violates a database constraint" -> "Импорт отменён сервером: конфликт данных. Ничего не сохранено.";
                            case "Tournament is read-only" -> "Соревнования доступны только для чтения.";
                            default -> {
                                String raw=json.readTree(response.body()).path("message").asText();
                                if(raw.startsWith("Overlapping rules at rows "))yield raw.replace("Overlapping rules at rows ","Пересекаются правила в строках ").replace(" and "," и ");
                                if(raw.startsWith("Category mismatch; explicit overrideReason required"))yield "Спортсмен не соответствует границам категории. Укажите причину исключения.";
                                if(path.contains("/category-rules")||path.contains("/totals")||path.contains("/categories/")||path.contains("/bout-rules"))yield raw.isBlank()?message:raw;
                                yield message;
                            }
                        };
                    } catch(Exception ignored) {}
                }
                throw new Failure(status,message,replace);
            }
            if (expected==204) return json.getNodeFactory().nullNode();
            try { JsonNode node=json.readTree(response.body()); if (node==null || (arrayResponse(path,method) ? !node.isArray() : !node.isObject())) throw protocolError(); return node; }
            catch (java.io.IOException ex) { throw protocolError(); }
        });
    }
    private static boolean arrayResponse(String path,String method) {
        path=path.split("\\?",2)[0];
        return (method.equals("PUT")&&path.contains("/category-rules/"))||method.equals("GET")&&(path.equals("/tournaments")||path.equals("/tournaments/trash")||path.equals("/disciplines")
                ||path.endsWith("/brackets")||path.endsWith("/mats")||path.endsWith("/access-grants")||path.endsWith("/clubs")||path.endsWith("/coaches")
                ||path.endsWith("/athletes")||path.endsWith("/entries")||path.endsWith("/disciplines")||path.endsWith("/category-rules")||path.endsWith("/bout-rules")||path.endsWith("/revisions")||path.endsWith("/attempts"));
    }
    private static Role role(JsonNode n) { try { return Role.valueOf(required(n,"role")); } catch (IllegalArgumentException ex) { throw protocolError(); } }
    private static Identity identity(JsonNode n) {
        try { return new Identity(role(n),uuid(n,"tournamentId"),uuid(n,"matId"),uuid(n,"sessionId"),Instant.parse(required(n,"expiresAt"))); }
        catch (RuntimeException ex) { throw protocolError(); }
    }
    private static UUID uuid(JsonNode n,String key) { JsonNode v=n.get(key); if(v==null || v.isNull()) return null; try {return UUID.fromString(required(n,key));}catch(IllegalArgumentException ex){throw protocolError();} }
    private static String required(JsonNode n,String key) { JsonNode v=n.get(key); if(v==null||!v.isTextual()||v.asText().isBlank()) throw protocolError(); return v.asText(); }
    private static Failure protocolError() { return new Failure(0,"Ответ сервера не соответствует протоколу Chingu Umpire System.",false); }
    public static Throwable unwrap(Throwable ex) { while((ex instanceof CompletionException||ex instanceof ExecutionException)&&ex.getCause()!=null) ex=ex.getCause(); return ex; }
}
