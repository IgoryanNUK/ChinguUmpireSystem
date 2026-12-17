package ru.cus.client.api;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import com.fasterxml.jackson.databind.ObjectMapper;
import ru.cus.client.config.ServerAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Test-only HTTP fixture: no real codes, tournament DB or sessions. Run main in IntelliJ. */
public final class AuthClientSelfTest {
    private static final String TOKEN="0123456789abcdefghijklmnopqrstuvwxyzABCDEF_";
    private static final String TOURNAMENT="8a314550-2c40-4712-9dc0-9b206e7fcf4a", MAT="c72d2f17-a013-498b-b270-8d55f7512937", SESSION="5bcf087e-b48c-467e-a72c-6e8bdd4c6ff6";
    private static final String EXPIRY="2099-12-31T12:00:00Z";
    public static void main(String[] args) throws Exception {
        var mapper=new ObjectMapper(); var role=new AtomicReference<>("SECRETARY"); var active=new AtomicBoolean();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1/auth/login",ex->{
            var body=mapper.readTree(ex.getRequestBody());
            if(!"test-only".equals(body.path("password").asText())) {send(ex,401,"{}");return;}
            active.set(true);role.set("SECRETARY");send(ex,200,"{\"token\":\""+TOKEN+"\",\"role\":\"SECRETARY\",\"expiresAt\":\""+EXPIRY+"\"}");
        });
        server.createContext("/api/v1/auth/code-login",ex->{
            var body=mapper.readTree(ex.getRequestBody());
            if(!"001234".equals(body.path("code").asText())){send(ex,401,"{}");return;}
            if(!body.path("replaceExisting").asBoolean()){send(ex,409,"{\"message\":\"Role or mat already controlled; confirm replaceExisting\"}");return;}
            active.set(true);role.set("ARBITER");send(ex,200,"{\"token\":\""+TOKEN+"\",\"role\":\"ARBITER\",\"expiresAt\":\""+EXPIRY+"\"}");
        });
        server.createContext("/api/v1/auth/me",ex->{
            if(!active.get() || !authorized(ex)){send(ex,401,"{}");return;}
            String suffix=role.get().equals("ARBITER")?",\"tournamentId\":\""+TOURNAMENT+"\",\"matId\":\""+MAT+"\",\"sessionId\":\""+SESSION+"\"":",\"tournamentId\":null,\"matId\":null,\"sessionId\":null";
            send(ex,200,"{\"role\":\""+role.get()+"\",\"expiresAt\":\""+EXPIRY+"\""+suffix+"}");
        });
        server.createContext("/api/v1/tournaments/active",ex->{
            if(!active.get()||!authorized(ex)){send(ex,401,"{}");return;}
            send(ex,200,role.get().equals("ARBITER")?"{\"tournament\":{\"id\":\""+TOURNAMENT+"\",\"name\":\"Test tournament\"}}":"{\"tournament\":null}");
        });
        server.createContext("/api/v1/tournaments/"+TOURNAMENT+"/mats/"+MAT,ex->{
            if(!active.get()||!authorized(ex)){send(ex,401,"{}");return;}
            send(ex,200,"{\"id\":\""+MAT+"\",\"number\":1,\"name\":\"Test mat\",\"enabled\":true,\"controllerConnected\":true}");
        });
        server.createContext("/api/v1/auth/logout",ex->{if(!authorized(ex)){send(ex,401,"{}");return;}active.set(false);ex.sendResponseHeaders(204,-1);ex.close();});
        server.start();
        try {
            var address=new ServerAddress("127.0.0.1",server.getAddress().getPort()); var client=new AuthClient();
            failure(()->client.login(address,false,"wrong",false).join(),401,false);
            var secretary=client.login(address,false,"test-only",false).join();
            if(secretary.identity().role()!=AuthClient.Role.SECRETARY || secretary.tournamentName()!=null || secretary.toString().contains(TOKEN))throw new AssertionError("Secretary result");
            client.logout(secretary.session()).join();failure(()->client.workspace(secretary.session()).join(),401,false);
            failure(()->client.login(address,true,"001234",false).join(),409,true);
            var arbiter=client.login(address,true,"001234",true).join();
            if(arbiter.identity().role()!=AuthClient.Role.ARBITER||!"Test tournament".equals(arbiter.tournamentName())||!MAT.equals(arbiter.identity().matId().toString())||!"Test mat".equals(arbiter.matName()))throw new AssertionError("Arbiter result");
            client.logout(arbiter.session()).join();
            System.out.println("AuthClientSelfTest passed");
        } finally {server.stop(0);}
    }
    private static boolean authorized(HttpExchange ex){return ("Bearer "+TOKEN).equals(ex.getRequestHeaders().getFirst("Authorization"));}
    private static void send(HttpExchange ex,int status,String text)throws IOException{byte[] bytes=text.getBytes(StandardCharsets.UTF_8);ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(status,bytes.length);try(var out=ex.getResponseBody()){out.write(bytes);}}
    private static void failure(Runnable run,int status,boolean replace){try{run.run();throw new AssertionError("Expected failure");}catch(CompletionException ex){if(!(AuthClient.unwrap(ex) instanceof AuthClient.Failure f)||f.status()!=status||f.replaceAllowed()!=replace)throw new AssertionError(ex);}}
}
