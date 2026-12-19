package ru.cus.client.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Tournament-scoped category and total operations; server owns all matching and history. */
public final class CategoryClient {
    public record Parameters(String name,String sex,int ageMin,int ageMax,String rankMin,String rankMax,
                             BigDecimal weightMin,BigDecimal weightMax,UUID boutRulesId){}
    public record RuleSet(List<Parameters> rules){public RuleSet{rules=List.copyOf(rules);}}
    public record CategoryInput(UUID disciplineId,Parameters parameters,String overrideReason,List<UUID> entryIds){
        public CategoryInput(UUID disciplineId,Parameters parameters,String overrideReason){this(disciplineId,parameters,overrideReason,null);}
    }
    public record AssignmentInput(UUID categoryId,String overrideReason){}
    public record MergeInput(List<UUID> sourceCategoryIds,Parameters parameters,String overrideReason){}
    public record ApprovalInput(String overrideReason){}
    public record BoutParameters(int roundCount,int roundDurationSeconds,int breakDurationSeconds){}
    public record BoutInput(String name,BoutParameters parameters){}
    public record Setup(List<JsonNode> disciplines,List<JsonNode> rules,List<JsonNode> bouts){}
    private final AuthClient api;
    private final AuthClient.Session session;
    private final UUID tournamentId;
    public UUID tournamentId(){return tournamentId;}
    public CategoryClient(AuthClient api,AuthClient.Session session,UUID tournamentId){this.api=api;this.session=session;this.tournamentId=Objects.requireNonNull(tournamentId);}
    private CompletableFuture<JsonNode> request(String path,String method,Object body,int status){return api.workflowRequest(session,tournamentId,path,method,body,status);}
    private CompletableFuture<List<JsonNode>> list(String path){return request(path,"GET",null,200).thenApply(CategoryClient::nodes);}
    public static List<JsonNode> nodes(JsonNode n){if(!n.isArray())throw new IllegalArgumentException("Некорректный список сервера.");List<JsonNode> result=new ArrayList<>();n.forEach(result::add);return List.copyOf(result);}
    public CompletableFuture<Boolean> verify(){return api.workspace(session).thenApply(w->tournamentId.equals(w.identity().tournamentId()));}
    public CompletableFuture<Setup> setup(){
        var d=list("disciplines");var r=list("category-rules");var b=list("bout-rules");
        return CompletableFuture.allOf(d,r,b).thenApply(v->new Setup(d.join(),r.join(),b.join()));
    }
    public CompletableFuture<List<JsonNode>> replace(UUID discipline,RuleSet rules){return request("category-rules/"+discipline,"PUT",rules,200).thenApply(CategoryClient::nodes);}
    public CompletableFuture<JsonNode> createBout(UUID discipline,BoutInput input){return request("bout-rules/"+discipline,"POST",input,201);}
    public CompletableFuture<JsonNode> preview(){return request("distribution/preview","GET",null,200);}
    public CompletableFuture<JsonNode> total(){return request("totals","GET",null,200);}
    public CompletableFuture<JsonNode> generate(){return generate(null,null,null,null);}
    public CompletableFuture<JsonNode> generate(UUID discipline,Integer min,Integer max,String sex){
        var q=new StringJoiner("&","?","");if(discipline!=null)q.add("disciplineId="+discipline);if(min!=null)q.add("ageMin="+min);if(max!=null)q.add("ageMax="+max);if(sex!=null&&!sex.isBlank())q.add("sex="+sex);
        return request("totals/generate"+(q.length()>1?q.toString():""),"POST",null,200);
    }
    public CompletableFuture<List<JsonNode>> brackets(boolean history){return list("brackets"+(history?"?includeCancelled=true":""));}
    public CompletableFuture<JsonNode> bracket(UUID id){return request("brackets/"+id,"GET",null,200);}
    public CompletableFuture<JsonNode> results(UUID id){return request("brackets/"+id+"/results","GET",null,200);}
    public CompletableFuture<JsonNode> settings(){return request("bracket-settings","GET",null,200);}
    public CompletableFuture<JsonNode> settings(boolean bronze){return request("bracket-settings","PUT",Map.of("thirdPlaceMatch",bronze),200);}
    public CompletableFuture<JsonNode> draw(UUID id,boolean bronze){return request("categories/"+id+"/draw","POST",Map.of("thirdPlaceMatch",bronze),201);}
    public CompletableFuture<JsonNode> drawBatch(List<UUID> ids,boolean bronze){return request("brackets/draw","POST",Map.of("categoryIds",ids,"thirdPlaceMatch",bronze),201);}
    public CompletableFuture<JsonNode> approveBatch(List<UUID> ids){return request("totals/approve","POST",Map.of("categoryIds",ids),200);}
    public CompletableFuture<JsonNode> slots(UUID id,List<UUID> entries){return request("brackets/"+id+"/slots","PUT",Map.of("entryIds",entries),200);}
    public CompletableFuture<JsonNode> swap(UUID bracket,UUID first,UUID second){return request("brackets/"+bracket+"/swap","POST",Map.of("firstEntryId",first,"secondEntryId",second),200);}
    public CompletableFuture<JsonNode> corners(UUID bracket,UUID match){return request("brackets/"+bracket+"/matches/"+match+"/corners","POST",null,200);}
    public CompletableFuture<JsonNode> start(UUID bracket,UUID match,Object input){return request("brackets/"+bracket+"/matches/"+match+"/attempts","POST",input,201);}
    public CompletableFuture<List<JsonNode>> attempts(UUID bracket,UUID match){return list("brackets/"+bracket+"/matches/"+match+"/attempts");}
    public CompletableFuture<JsonNode> finish(UUID bracket,UUID match,UUID attempt,Object input){return request("brackets/"+bracket+"/matches/"+match+"/attempts/"+attempt+"/finish","POST",input,200);}
    public CompletableFuture<JsonNode> recoverFight(UUID bracket,UUID match,UUID expectedAttempt){var body=new HashMap<String,Object>();body.put("expectedAttemptId",expectedAttempt);return request("brackets/"+bracket+"/matches/"+match+"/recover","POST",body,200);}
    public CompletableFuture<JsonNode> cancelAttempt(UUID bracket,UUID match,UUID attempt){return request("brackets/"+bracket+"/matches/"+match+"/attempts/"+attempt+"/cancel","POST",null,200);}
    public CompletableFuture<JsonNode> resetPreview(UUID bracket,UUID match){return request("brackets/"+bracket+"/matches/"+match+"/reset-preview","GET",null,200);}
    public CompletableFuture<JsonNode> resetFight(UUID bracket,UUID match,List<UUID> accepted,List<UUID> retired){return request("brackets/"+bracket+"/matches/"+match+"/reset","POST",Map.of("acceptedAttemptIds",accepted,"retireMatchIds",retired,"reason","Повторное проведение боя"),200);}
    public CompletableFuture<JsonNode> order(UUID id,List<Integer> numbers){return request("brackets/"+id+"/order","PUT",Map.of("matchNumbers",numbers),200);}
    public CompletableFuture<JsonNode> cancel(UUID id){return request("brackets/"+id+"/cancel","POST",null,200);}
    public CompletableFuture<List<JsonNode>> disciplines(){return list("disciplines");}
    public CompletableFuture<List<JsonNode>> mats(){return list("mats");}
    public AuthClient.Role role(){return session.role();}
    public CompletableFuture<JsonNode> mat(UUID mat){return request("mats/"+mat,"GET",null,200);}
    public CompletableFuture<JsonNode> takeMatControl(UUID mat){return request("mats/"+mat+"/control","POST",Map.of("replaceExisting",true),200);}
    public CompletableFuture<JsonNode> fightQueue(UUID mat){return request("mats/"+mat+"/fights","GET",null,200);}
    public CompletableFuture<JsonNode> nextFight(UUID mat,UUID match){var body=new HashMap<String,Object>();body.put("matchId",match);return request("mats/"+mat+"/next-match","PUT",body,200);}
    public CompletableFuture<JsonNode> correctFight(UUID bracket,UUID match,List<UUID> accepted,List<UUID> retired,Object result){return request("brackets/"+bracket+"/matches/"+match+"/correct","POST",Map.of("confirmation",Map.of("acceptedAttemptIds",accepted,"retireMatchIds",retired,"reason","Исправление результата"),"result",result),200);}
    public CompletableFuture<JsonNode> tiebreak(UUID bracket){return request("brackets/"+bracket+"/tiebreak","POST",null,200);}
    public CompletableFuture<JsonNode> queue(UUID mat){return request("mats/"+mat+"/queue","GET",null,200);}
    public CompletableFuture<JsonNode> queue(UUID mat,List<UUID> ids){return request("mats/"+mat+"/queue","PUT",Map.of("bracketIds",ids),200);}
    public CompletableFuture<JsonNode> assignMat(UUID bracket,UUID mat){return request("brackets/"+bracket+"/assignment","PUT",Map.of("matId",mat),200);}
    public CompletableFuture<JsonNode> recall(UUID bracket){return request("brackets/"+bracket+"/assignment","DELETE",null,200);}
    public CompletableFuture<JsonNode> reopen(UUID bracket,UUID mat){return request("brackets/"+bracket+"/reopen","POST",Map.of("matId",mat),200);}
    public CompletableFuture<JsonNode> submit(UUID bracket){return request("brackets/"+bracket+"/submit","POST",null,200);}

    public CompletableFuture<JsonNode> create(CategoryInput input){return request("categories","POST",input,201);}
    public CompletableFuture<JsonNode> rename(UUID category,String name){return request("categories/"+category+"/name","PUT",Map.of("name",name),200);}
    public CompletableFuture<JsonNode> remove(UUID category){return request("categories/"+category+"/remove","POST",null,200);}
    public CompletableFuture<JsonNode> edit(UUID category,CategoryInput input){return request("categories/"+category,"PUT",input,200);}
    public CompletableFuture<JsonNode> assign(UUID entry,AssignmentInput input){return request("totals/entries/"+entry,"PUT",input,200);}
    public CompletableFuture<JsonNode> merge(UUID category,MergeInput input){return request("categories/"+category+"/merge","POST",input,200);}
    public CompletableFuture<JsonNode> archive(UUID category){return request("categories/"+category+"/archive","POST",null,204);}
    public CompletableFuture<JsonNode> approve(UUID category,ApprovalInput input){return request("categories/"+category+"/approve","POST",input,200);}
}
