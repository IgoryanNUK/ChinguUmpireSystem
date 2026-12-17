package ru.cus.client.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.*;
import ru.cus.client.config.ServerAddress;
import ru.cus.client.api.AdministrationModels.*;
import ru.cus.client.api.TournamentModels.Draft;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.*;

public final class AdministrationClientSelfTest {
    private static final String TOKEN="fixture_only_0123456789abcdefghijk", ID="d10500fa-0d8c-493e-ae35-a631757868b5",
            DISC="00000000-0000-4000-8000-000000000001", MAT="7f7da0c0-a206-48f9-ae8a-eb5a2aacc18c", GRANT="8a314550-2c40-4712-9dc0-9b206e7fcf4a";
    private static final String PREFIX="/api/v1", BASE="/tournaments/"+ID;
    private static final String TOURNAMENT="""
            {"id":"%s","name":"Fixture","startDate":"2026-12-20","endDate":"2026-12-20","ageReferenceDate":"2026-12-20",
            "status":"ACTIVE","databaseState":"READY","location":"","description":""}
            """.formatted(ID);
    private static final String CONFIG="""
            {"thirdPlaceMatch":null,"resultDetail":"BASIC","disciplines":[{"id":"%s","code":"TUL","name":"Туль","enabled":true}],"ageReferenceEditable":true}
            """.formatted(DISC);
    private static final String MAT_JSON="""
            {"id":"%s","number":1,"name":"Доянг 1","enabled":true,"controllerConnected":false}
            """.formatted(MAT);
    private static final String GRANT_JSON="""
            {"id":"%s","role":"ARBITER","matId":"%s","label":"Доянг 1","createdAt":"2026-12-16T12:00:00+00:00","expiresAt":"2099-12-31T12:00:00+00:00","revokedAt":null}
            """.formatted(GRANT,MAT);
    public static void main(String[] args) throws Exception {
        ObjectMapper json=new ObjectMapper();AtomicBoolean active=new AtomicBoolean(true);
        AtomicInteger logins=new AtomicInteger(),meCalls=new AtomicInteger();
        AtomicReference<Throwable> handlerFailure=new AtomicReference<>();
        Set<String> calls=java.util.concurrent.ConcurrentHashMap.newKeySet();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext(PREFIX,ex->{
            try {
                String path=ex.getRequestURI().getPath().substring(PREFIX.length()), method=ex.getRequestMethod();
                calls.add(method+" "+path);
                if(path.equals("/auth/login")){
                    logins.incrementAndGet();
                    send(ex,200,"{\"token\":\""+TOKEN+"\",\"role\":\"SECRETARY\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");return;
                }
                if(!active.get()||!("Bearer "+TOKEN).equals(ex.getRequestHeaders().getFirst("Authorization"))){send(ex,401,"{}");return;}
                switch(method+" "+path){
                    case "GET /auth/me" -> {meCalls.incrementAndGet();send(ex,200,"{\"role\":\"SECRETARY\",\"tournamentId\":\""+ID+"\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");}
                    case "GET /tournaments/active" -> send(ex,200,"{\"tournament\":"+TOURNAMENT+"}");
                    case "GET /tournaments/trash" -> send(ex,200,"["+TOURNAMENT+"]");
                    case "POST /auth/logout" -> {active.set(false);send(ex,204,"");}
                    case "GET "+BASE+"/configuration" -> send(ex,200,CONFIG);
                    case "PUT "+BASE+"/configuration" -> {
                        var body=json.readTree(ex.getRequestBody());
                        check(body.path("thirdPlaceMatch").asBoolean()&&body.path("resultDetail").asText().equals("DETAILED")&&body.path("enabledDisciplines").path(DISC).asBoolean(),"config body");
                        send(ex,200,CONFIG.replace("null","true").replace("BASIC","DETAILED"));
                    }
                    case "PUT "+BASE -> {var b=json.readTree(ex.getRequestBody());check(b.path("name").asText().equals("Edited")&&b.path("ageReferenceDate").asText().equals("2026-12-20"),"metadata");send(ex,200,TOURNAMENT.replace("Fixture","Edited"));}
                    case "DELETE "+BASE -> send(ex,204,"");
                    case "POST "+BASE+"/restore" -> send(ex,200,TOURNAMENT);
                    case "GET "+BASE+"/mats" -> send(ex,200,"["+MAT_JSON+"]");
                    case "POST "+BASE+"/mats" -> {var b=json.readTree(ex.getRequestBody());check(b.path("name").asText().equals("Доянг 1"),"mat body");send(ex,201,MAT_JSON);}
                    case "PUT "+BASE+"/mats/"+MAT -> send(ex,200,MAT_JSON);
                    case "GET "+BASE+"/access-grants" -> send(ex,200,"["+GRANT_JSON+"]");
                    case "POST "+BASE+"/access-grants" -> {
                        var b=json.readTree(ex.getRequestBody());check(b.path("role").asText().equals("ARBITER")&&b.path("matId").asText().equals(MAT)&&b.path("validHours").asInt()==24,"grant body");
                        send(ex,201,"{\"grant\":"+GRANT_JSON+",\"code\":\"001234\"}");
                    }
                    case "DELETE "+BASE+"/access-grants/"+GRANT -> send(ex,204,"");
                    default -> send(ex,404,"{}");
                }
            }catch(Throwable failure){handlerFailure.set(failure);send(ex,500,"{}");}
        });
        server.start();Path tmp=Files.createTempDirectory("cus-session-fixture");
        SessionStore.Protector protector=SessionStore.windowsProtector();
        boolean dpapi=protector!=null;
        if(!dpapi)protector=new SessionStore.Protector(){
            // TEST ONLY: keep fixture plaintext in memory, never save it to disk.
            private byte[] memory;
            public byte[] protect(byte[] b){memory=b.clone();return new byte[]{1,2,3,4};}
            public byte[] unprotect(byte[] b){return memory.clone();}
        };
        Path file=tmp.resolve("session.dat");
        try{
            var address=new ServerAddress("127.0.0.1",server.getAddress().getPort());var api=new AuthClient();
            var workspace=api.login(address,false,"fixture",false).join();
            var store=new SessionStore(file,protector);store.save(workspace);
            check(!new String(Files.readAllBytes(file),StandardCharsets.ISO_8859_1).contains(TOKEN),"plaintext token");
            var saved=new SessionStore(file,protector).load().orElseThrow();
            check(!saved.toString().contains(TOKEN),"redacted token");
            var resumed=new AuthClient().resume(saved,address).join();
            check(logins.get()==1&&meCalls.get()==2&&resumed.identity().role()==AuthClient.Role.SECRETARY,"resume without new login");
            int prior=meCalls.get();
            fail(()->api.resume(saved,new ServerAddress("localhost",address.port())).join(),401);
            fail(()->api.resume(new SessionStore.Saved(address,saved.role(),Instant.EPOCH,TOKEN),address).join(),401);
            check(meCalls.get()==prior,"wrong endpoint/expired sent request");
            var session=resumed.session();UUID id=UUID.fromString(ID),mat=UUID.fromString(MAT),grant=UUID.fromString(GRANT);
            check(api.configuration(session,id).join().thirdPlaceMatch()==null,"unconfigured bronze");
            var config=api.saveConfiguration(session,id,new ConfigurationInput(true,ResultDetail.DETAILED,Map.of(UUID.fromString(DISC),true))).join();
            check(Boolean.TRUE.equals(config.thirdPlaceMatch()),"saved config");
            LocalDate day=LocalDate.of(2026,12,20);
            check(api.updateTournament(session,id,new Draft("Edited",day,day,day,"","",null)).join().name().equals("Edited"),"metadata result");
            check(api.access(session,id).join().mats().size()==1,"mats");
            api.saveMat(session,id,null,new MatInput("Доянг 1",true)).join();api.saveMat(session,id,mat,new MatInput("Доянг 1",true)).join();
            var created=api.createGrant(session,id,new GrantInput(AuthClient.Role.ARBITER,mat,"Доянг 1",24)).join();
            check(created.code().equals("001234")&&!created.toString().contains("001234"),"code and redaction");
            api.revokeGrant(session,id,grant).join();api.deleteTournament(session,id).join();
            check(api.trash(session).join().size()==1,"trash");check(api.restoreTournament(session,id).join().id().equals(id),"restore");
            api.logout(session).join();fail(()->api.resume(saved,address).join(),401);store.clear();
            check(store.load().isEmpty()&&!Files.exists(file),"logout local storage");
            if(handlerFailure.get()!=null)throw new AssertionError(handlerFailure.get());
            System.out.println("AdministrationClientSelfTest passed ("+(dpapi?"real Windows DPAPI":"fixture protector; DPAPI not run")+")");
        }finally{server.stop(0);Files.deleteIfExists(file);Files.deleteIfExists(tmp);}
    }
    private static void send(HttpExchange ex,int status,String text)throws IOException{
        if(status==204){ex.sendResponseHeaders(status,-1);ex.close();return;}
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);ex.getResponseHeaders().set("Content-Type","application/json");
        ex.sendResponseHeaders(status,bytes.length);try(var out=ex.getResponseBody()){out.write(bytes);}
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static void fail(Runnable op,int status){try{op.run();throw new AssertionError("Expected failure");}catch(CompletionException ex){check(AuthClient.unwrap(ex) instanceof AuthClient.Failure f&&f.status()==status,"unexpected failure");}}
}
