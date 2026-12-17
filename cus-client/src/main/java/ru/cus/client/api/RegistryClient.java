package ru.cus.client.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.concurrent.*;
import java.math.BigDecimal;

/** All resources are scoped to the tournament selected when the page was opened. */
public final class RegistryClient {
    public enum Resource {
        ATHLETES("athletes"), CLUBS("clubs"), COACHES("coaches"), ENTRIES("entries"), DISCIPLINES("disciplines");
        final String path;
        Resource(String path){this.path=path;}
    }
    public record Data(List<JsonNode> athletes,List<JsonNode> clubs,List<JsonNode> coaches,
                       List<JsonNode> entries,List<JsonNode> disciplines,Map<String,String> categoryByEntry) {
        public Data(List<JsonNode> athletes,List<JsonNode> clubs,List<JsonNode> coaches,List<JsonNode> entries,List<JsonNode> disciplines){
            this(athletes,clubs,coaches,entries,disciplines,Map.of());
        }
        public List<JsonNode> list(Resource resource){return switch(resource){
            case ATHLETES->athletes;case CLUBS->clubs;case COACHES->coaches;case ENTRIES->entries;case DISCIPLINES->disciplines;};}
        public JsonNode lookup(Resource resource,String id){return list(resource).stream().filter(n->id.equals(n.path("id").asText())).findFirst().orElse(null);}
    }
    public record ClubInput(String name,String shortName,String region){}
    public record CoachInput(String lastName,String firstName,String middleName){}
    public record AthleteInput(String lastName,String firstName,String middleName,String birthDate,
            String sex,String technicalRank,String sportRank,BigDecimal declaredWeight,BigDecimal measuredWeight,
            UUID clubId,UUID coachId,String medicalStatus,String status){}
    public record ImportRow(String lastName,String firstName,String middleName,String birthDate,String sex,
            String technicalRank,String sportRank,BigDecimal declaredWeight,String medicalStatus,String club,UUID clubId,
            CoachInput coach,UUID coachId,List<String> disciplines){}
    public record Batch(List<ImportRow> athletes){public Batch{athletes=List.copyOf(athletes);}}
    private final AuthClient api;
    private final AuthClient.Session session;
    private final UUID tournamentId;
    public RegistryClient(AuthClient api,AuthClient.Session session,UUID tournamentId){
        this.api=api;this.session=session;this.tournamentId=Objects.requireNonNull(tournamentId);
    }
    public CompletableFuture<Boolean> verify(){return api.workspace(session).thenApply(w->tournamentId.equals(w.identity().tournamentId()));}
    public CompletableFuture<Data> load(){
        var a=list(Resource.ATHLETES);var b=list(Resource.CLUBS);var c=list(Resource.COACHES);
        var e=list(Resource.ENTRIES);var d=list(Resource.DISCIPLINES);
        var totals=api.registryRequest(session,tournamentId,"totals","GET",null,200)
                .thenApply(RegistryClient::categoryNames).exceptionally(ex->{
                    Throwable cause=AuthClient.unwrap(ex);
                    if(cause instanceof AuthClient.Failure f&&f.status()==401)throw new CompletionException(cause);
                    // Keep the registry usable if the optional category view cannot be loaded.
                    return null;
                });
        return CompletableFuture.allOf(a,b,c,e,d,totals).thenApply(v->new Data(a.join(),b.join(),c.join(),e.join(),d.join(),totals.join()));
    }
    static Map<String,String> categoryNames(JsonNode total){
        JsonNode categories=total.path("categories");
        if(!categories.isArray())throw new IllegalArgumentException("Invalid category view");
        Map<String,String> result=new HashMap<>();
        for(JsonNode view:categories){
            String name=view.path("category").path("parameters").path("name").asText("");
            if(name.isBlank()||!view.path("members").isArray())throw new IllegalArgumentException("Invalid category");
            for(JsonNode member:view.path("members")){
                String id=member.path("entryId").asText("");
                UUID.fromString(id);if(result.putIfAbsent(id,name)!=null)throw new IllegalArgumentException("Duplicate category assignment");
            }
        }
        return Map.copyOf(result);
    }
    private CompletableFuture<List<JsonNode>> list(Resource r){
        return api.registryRequest(session,tournamentId,r.path,"GET",null,200).thenApply(n->{
            List<JsonNode> rows=new ArrayList<>();n.forEach(row->{
                if(!row.isObject()||!row.path("id").isTextual())throw new IllegalStateException("Invalid registry response");
                UUID.fromString(row.path("id").asText());rows.add(row);
            });return List.copyOf(rows);
        });
    }
    public CompletableFuture<JsonNode> save(Resource r,UUID id,Object input){
        if(r==Resource.DISCIPLINES)throw new IllegalArgumentException();
        return api.registryRequest(session,tournamentId,r.path+(id==null?"":"/"+id),id==null?"POST":"PUT",input,id==null?201:200);
    }
    public CompletableFuture<JsonNode> delete(Resource r,UUID id){
        if(r==Resource.DISCIPLINES)throw new IllegalArgumentException();
        return api.registryRequest(session,tournamentId,r.path+"/"+Objects.requireNonNull(id),"DELETE",null,204);
    }
    public CompletableFuture<JsonNode> preview(Batch batch){return api.registryRequest(session,tournamentId,"import/preview","POST",batch,200);}
    public CompletableFuture<JsonNode> commit(Batch batch){return api.registryRequest(session,tournamentId,"import/commit","POST",batch,201);}
}
