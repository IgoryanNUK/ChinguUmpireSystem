package ru.cus.client.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import ru.cus.client.config.ServerAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CompletionException;
import static ru.cus.client.api.TournamentModels.*;

/** Local HTTP fixture, does not touch PostgreSQL or a real tournament. */
public final class TournamentClientSelfTest {
    private static final String TOKEN="abcdefghijklmnopqrstuvwxyz0123456789ABCDEF_";
    private static final UUID ID=UUID.fromString("8a314550-2c40-4712-9dc0-9b206e7fcf4a");
    private static final String DATA="{\"id\":\""+ID+"\",\"name\":\"Test\",\"startDate\":\"2026-12-20\",\"endDate\":\"2026-12-20\",\"ageReferenceDate\":\"2026-12-20\",\"location\":null,\"description\":null,\"status\":\"ACTIVE\",\"databaseState\":\"READY\"}";
    public static void main(String[] args)throws Exception {
        var mapper=new ObjectMapper();var exists=new AtomicBoolean();var active=new AtomicBoolean();var valid=new AtomicBoolean(true);
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1/auth/login",ex->send(ex,200,"{\"token\":\""+TOKEN+"\",\"role\":\"SECRETARY\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}"));
        server.createContext("/api/v1/auth/me",ex->{if(!authorized(ex,valid))return;send(ex,200,"{\"role\":\"SECRETARY\",\"tournamentId\":"+(active.get()?"\""+ID+"\"":"null")+",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");});
        server.createContext("/api/v1/tournaments/active",ex->{if(!authorized(ex,valid))return;send(ex,200,"{\"tournament\":"+(active.get()?DATA:"null")+"}");});
        server.createContext("/api/v1/disciplines",ex->{if(!authorized(ex,valid))return;send(ex,200,"[{\"name\":\"Sparring\",\"enabled\":true}]");});
        server.createContext("/api/v1/tournaments/"+ID+"/open",ex->{if(!authorized(ex,valid))return;active.set(true);send(ex,200,DATA);});
        server.createContext("/api/v1/tournaments/close",ex->{if(!authorized(ex,valid))return;active.set(false);ex.sendResponseHeaders(204,-1);ex.close();});
        server.createContext("/api/v1/tournaments",ex->{if(!authorized(ex,valid))return;
            if(ex.getRequestMethod().equals("GET")){send(ex,200,exists.get()?"["+DATA+"]":"[]");return;}
            var body=mapper.readTree(ex.getRequestBody());
            if(!body.path("name").asText().equals("Test") || !body.path("startDate").asText().equals("2026-12-20") || !body.path("activate").isBoolean() || body.path("activate").asBoolean()){send(ex,400,"{}");return;}
            exists.set(true);send(ex,201,DATA);
        });
        server.start();
        try {
            var client=new AuthClient();var address=new ServerAddress("127.0.0.1",server.getAddress().getPort());var session=client.login(address,false,"test-only",false).join().session();
            check(client.tournaments(session).join().tournaments().isEmpty());
            check(client.createTournament(session,new Draft("Test",LocalDate.of(2026,12,20),null,null,null,null,null)).join().id().equals(ID));
            var closed=client.tournaments(session).join();check(closed.active()==null && closed.tournaments().size()==1);
            client.openTournament(session,ID).join();var opened=client.tournaments(session).join();check(opened.active().id().equals(ID) && opened.disciplines().size()==1);
            client.closeTournament(session).join();check(client.tournaments(session).join().active()==null);
            valid.set(false);try{client.tournaments(session).join();throw new AssertionError("Expected 401");}catch(CompletionException ex){check(AuthClient.unwrap(ex) instanceof AuthClient.Failure f && f.status()==401);}
            System.out.println("TournamentClientSelfTest passed");
        }finally{server.stop(0);}
    }
    private static boolean authorized(HttpExchange ex,AtomicBoolean valid)throws IOException{if(valid.get()&&("Bearer "+TOKEN).equals(ex.getRequestHeaders().getFirst("Authorization")))return true;send(ex,401,"{}");return false;}
    private static void send(HttpExchange ex,int status,String text)throws IOException{byte[] bytes=text.getBytes(StandardCharsets.UTF_8);ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(status,bytes.length);try(var out=ex.getResponseBody()){out.write(bytes);}}
    private static void check(boolean value){if(!value)throw new AssertionError();}
}
