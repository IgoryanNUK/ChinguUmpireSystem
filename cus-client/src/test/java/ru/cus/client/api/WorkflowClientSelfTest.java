package ru.cus.client.api;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.*;
import ru.cus.client.config.ServerAddress;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Verifies transport against explicit 9.1 route and payload shapes, including filtered generation and null BYE positions. */
public final class WorkflowClientSelfTest {
    public static void main(String[] args)throws Exception{
        UUID tour=UUID.randomUUID(),d=UUID.randomUUID(),category=UUID.randomUUID(),b=UUID.randomUUID(),m=UUID.randomUUID(),e=UUID.randomUUID();
        var json=new ObjectMapper();var failure=new AtomicReference<Throwable>();var seen=new HashSet<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1",ex->{try{
            String path=ex.getRequestURI().getPath(),method=ex.getRequestMethod();
            if(path.equals("/api/v1/auth/login")){send(ex,200,"{\"token\":\"fixture_only_0123456789abcdefghijk\",\"role\":\"SECRETARY\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");return;}
            check("Bearer fixture_only_0123456789abcdefghijk".equals(ex.getRequestHeaders().getFirst("Authorization")),"auth");
            if(path.equals("/api/v1/auth/me")){send(ex,200,"{\"role\":\"SECRETARY\",\"tournamentId\":\""+tour+"\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");return;}
            if(path.equals("/api/v1/tournaments/active")){send(ex,200,"{\"tournament\":{\"id\":\""+tour+"\",\"name\":\"Fixture\"}}");return;}
            String prefix="/api/v1/tournaments/"+tour+"/";check(path.startsWith(prefix),"scope");String resource=path.substring(prefix.length());String route=method+" "+resource;seen.add(route);
            var body=json.readTree(ex.getRequestBody());String query=ex.getRequestURI().getQuery();
            if(route.equals("GET brackets")){check("includeCancelled=true".equals(query),"history");send(ex,200,"[]");}
            else if(route.equals("GET mats"))send(ex,200,"[]");
            else if(route.equals("GET bracket-settings"))send(ex,200,"{\"thirdPlaceMatch\":true}");
            else if(route.equals("PUT bracket-settings")){check(body.path("thirdPlaceMatch").isBoolean(),"bronze default");send(ex,200,"{}");}
            else if(route.equals("POST totals/generate")){check(query.contains("disciplineId="+d)&&query.contains("ageMin=8")&&query.contains("ageMax=9")&&query.contains("sex=MALE"),"scope query");send(ex,200,"{}");}
            else if(route.equals("POST categories/"+category+"/draw")){check(body.path("thirdPlaceMatch").asBoolean(),"bronze");send(ex,201,"{}");}
            else if(route.equals("PUT brackets/"+b+"/slots")){check(body.path("entryIds").get(1).isNull()&&body.path("entryIds").get(0).asText().equals(e.toString()),"BYE");send(ex,200,"{}");}
            else if(route.equals("PUT brackets/"+b+"/order")){check(body.path("matchNumbers").size()==3&&body.path("matchNumbers").get(0).asInt()==3,"order");send(ex,200,"{}");}
            else if(route.equals("PUT mats/"+m+"/queue")){check(body.path("bracketIds").get(0).asText().equals(b.toString()),"queue");send(ex,200,"{}");}
            else if(route.equals("PUT brackets/"+b+"/assignment")||route.equals("POST brackets/"+b+"/reopen")){check(body.path("matId").asText().equals(m.toString()),"assignment");send(ex,200,"{}");}
            else if(Set.of("GET brackets/"+b,"GET brackets/"+b+"/results","GET mats/"+m+"/queue","DELETE brackets/"+b+"/assignment","POST brackets/"+b+"/cancel","POST brackets/"+b+"/submit").contains(route))send(ex,200,"{}");
            else throw new AssertionError(route);
        }catch(Throwable e1){failure.set(e1);e1.printStackTrace();send(ex,500,"{}");}});server.start();
        try{
            var auth=new AuthClient();var s=auth.login(new ServerAddress("127.0.0.1",server.getAddress().getPort()),false,"fixture",false).join().session();var api=new CategoryClient(auth,s,tour);
            api.generate(d,8,9,"MALE").join();api.brackets(true).join();api.settings().join();api.settings(false).join();api.draw(category,true).join();api.bracket(b).join();api.results(b).join();
            api.slots(b,Arrays.asList(e,null)).join();api.order(b,List.of(3,1,2)).join();api.mats().join();api.queue(m).join();api.queue(m,List.of(b)).join();api.assignMat(b,m).join();api.recall(b).join();api.cancel(b).join();api.reopen(b,m).join();api.submit(b).join();
            if(failure.get()!=null)throw new AssertionError(failure.get());check(seen.size()==17,"all routes: "+seen.size());System.out.println("WorkflowClientSelfTest passed");
        }finally{server.stop(0);}
    }
    private static void send(HttpExchange ex,int status,String text)throws java.io.IOException{byte[] bytes=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(status,bytes.length);try(var out=ex.getResponseBody()){out.write(bytes);}}
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
}
