package ru.cus.client.api;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.*;
import ru.cus.client.config.ServerAddress;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.charset.StandardCharsets;

/** Exercise the actual AuthClient/CategoryClient HTTP transport against a
 * disposable protocol fixture. No live tournament data or JavaFX required. */
public final class FightRecoveryClientSelfTest {
    public static void main(String[] args)throws Exception{
        UUID tour=UUID.randomUUID(),bracket=UUID.randomUUID(),match=UUID.randomUUID(),red=UUID.randomUUID(),blue=UUID.randomUUID();
        UUID first=UUID.randomUUID(),second=UUID.randomUUID();
        String token="fixture_only_0123456789abcdefghijk",prefix="/api/v1/tournaments/"+tour+"/brackets/"+bracket+"/matches/"+match;
        var mapper=new ObjectMapper();var error=new AtomicReference<Throwable>();
        var running=new AtomicReference<UUID>(first);
        var history=new ArrayList<UUID>();history.add(first);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1",ex->{try{
            String path=ex.getRequestURI().getPath(),method=ex.getRequestMethod();
            if(path.equals("/api/v1/auth/login")){send(ex,200,"{\"token\":\""+token+"\",\"role\":\"SECRETARY\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");return;}
            check(("Bearer "+token).equals(ex.getRequestHeaders().getFirst("Authorization")),"authorization");
            if(path.equals("/api/v1/auth/me")){send(ex,200,"{\"role\":\"SECRETARY\",\"tournamentId\":\""+tour+"\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");return;}
            if(path.equals("/api/v1/tournaments/active")){send(ex,200,"{\"tournament\":{\"id\":\""+tour+"\",\"name\":\"Fixture\"}}");return;}
            if(path.equals(prefix+"/attempts")&&method.equals("GET")){
                var array=mapper.createArrayNode();
                for(UUID id:history)array.addObject().put("id",id.toString()).put("status",id.equals(running.get())?"IN_PROGRESS":"CANCELLED");
                send(ex,200,array.toString());return;
            }
            if(path.equals(prefix+"/recover")&&method.equals("POST")){
                var body=mapper.readTree(ex.getRequestBody());check(body.has("expectedAttemptId"),"explicit expected identity");
                UUID expected=body.path("expectedAttemptId").isNull()?null:UUID.fromString(body.path("expectedAttemptId").asText());
                if(!Objects.equals(expected,running.get())){send(ex,409,"{\"message\":\"Running match changed; refresh\"}");return;}
                running.set(null);send(ex,200,"{\"bracket\":{},\"matches\":[{\"id\":\""+match+"\",\"status\":\"READY\"}]}");return;
            }
            if(path.equals(prefix+"/attempts")&&method.equals("POST")){
                var body=mapper.readTree(ex.getRequestBody());
                check(red.toString().equals(body.path("redEntryId").asText())&&blue.toString().equals(body.path("blueEntryId").asText()),"participants");
                check(running.get()==null,"start must follow recovery");running.set(second);history.add(second);
                send(ex,201,"{\"id\":\""+second+"\",\"status\":\"IN_PROGRESS\"}");return;
            }
            throw new AssertionError(method+" "+path);
        }catch(Throwable e){error.set(e);send(ex,500,"{}");}});
        server.start();
        try{
            var address=new ServerAddress("127.0.0.1",server.getAddress().getPort());
            var auth=new AuthClient();
            var api=new CategoryClient(auth,auth.login(address,false,"fixture",false).join().session(),tour);
            // Reopening the client reads the server's unfinished attempt as an
            // array, then confirms and cancels that specific attempt.
            var attempts=api.attempts(bracket,match).join();
            check(attempts.size()==1&&attempts.getFirst().path("id").asText().equals(first.toString()),"running history array");
            try{api.recoverFight(bracket,match,UUID.randomUUID()).join();throw new AssertionError("stale recovery must fail");}
            catch(CompletionException ex){check(AuthClient.unwrap(ex) instanceof AuthClient.Failure f&&f.status()==409,"conflict status");}
            check(first.equals(running.get()),"stale request preserved running attempt");
            var recovered=api.recoverFight(bracket,match,first).join();
            check(recovered.path("matches").get(0).path("status").asText().equals("READY"),"recovery object");
            var fresh=api.start(bracket,match,Map.of("redEntryId",red,"blueEntryId",blue,"parameters",Map.of())).join();
            check(fresh.path("id").asText().equals(second.toString()),"restart object");
            var after=api.attempts(bracket,match).join();
            check(after.size()==2&&after.getFirst().path("status").asText().equals("CANCELLED")&&after.getLast().path("status").asText().equals("IN_PROGRESS"),"history after restart");
            api.recoverFight(bracket,match,second).join();
            api.recoverFight(bracket,match,null).join(); // orphan status, no active attempt
            if(error.get()!=null)throw new AssertionError(error.get());
            System.out.println("FightRecoveryClientSelfTest passed");
        }finally{server.stop(0);}
    }
    private static void send(HttpExchange ex,int status,String text)throws java.io.IOException{
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);ex.getResponseHeaders().set("Content-Type","application/json");
        ex.sendResponseHeaders(status,bytes.length);try(var out=ex.getResponseBody()){out.write(bytes);}
    }
    private static void check(boolean b,String description){if(!b)throw new AssertionError(description);}
}
