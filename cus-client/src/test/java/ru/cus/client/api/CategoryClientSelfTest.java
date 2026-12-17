package ru.cus.client.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.*;
import ru.cus.client.config.ServerAddress;
import ru.cus.client.api.CategoryClient.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.net.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

public final class CategoryClientSelfTest {
    public static void main(String[] args)throws Exception{
        UUID tour=UUID.randomUUID(),discipline=UUID.randomUUID(),cat=UUID.randomUUID(),other=UUID.randomUUID(),entry=UUID.randomUUID();
        String token="fixture_only_0123456789abcdefghijk",base="/api/v1/tournaments/"+tour;
        var mapper=new ObjectMapper();var failure=new AtomicReference<Throwable>();var calls=java.util.concurrent.ConcurrentHashMap.<String>newKeySet();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1",ex->{
            try{
                String path=ex.getRequestURI().getPath(),method=ex.getRequestMethod();
                if(path.equals("/api/v1/auth/login")){send(ex,200,"{\"token\":\""+token+"\",\"role\":\"SECRETARY\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");return;}
                check(("Bearer "+token).equals(ex.getRequestHeaders().getFirst("Authorization")),"authorization");
                if(path.equals("/api/v1/auth/me")){send(ex,200,"{\"role\":\"SECRETARY\",\"tournamentId\":\""+tour+"\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");return;}
                if(path.equals("/api/v1/tournaments/active")){send(ex,200,"{\"tournament\":{\"id\":\""+tour+"\",\"name\":\"Fixture\"}}");return;}
                check(path.startsWith(base+"/"),"tournament scope");
                String resource=path.substring(base.length());calls.add(method+" "+resource);
                var body=mapper.readTree(ex.getRequestBody());
                switch(method+" "+resource){
                    case "GET /disciplines","GET /category-rules","GET /bout-rules"->send(ex,200,"[]");
                    case "GET /distribution/preview","GET /totals"->send(ex,200,"{\"categories\":[],\"unassigned\":[],\"excluded\":[]}");
                    case "POST /totals/generate"->send(ex,200,"{\"createdCategories\":2,\"assignedEntries\":4,\"skippedEntryIds\":[],\"total\":{\"categories\":[],\"unassigned\":[],\"excluded\":[]}}");
                    case "POST /categories"->{check(body.path("disciplineId").asText().equals(discipline.toString())&&body.path("parameters").path("weightMax").decimalValue().compareTo(new BigDecimal("40"))==0,"create body");send(ex,201,"{}");}
                    default->{
                        if(method.equals("PUT")&&resource.equals("/category-rules/"+discipline)){check(body.path("rules").isArray()&&body.path("rules").get(0).path("rankMin").asText().equals("GUP_6"),"replace body");send(ex,200,"[]");}
                        else if(method.equals("PUT")&&resource.equals("/totals/entries/"+entry)){check(body.has("categoryId")&&body.path("categoryId").isNull(),"unassign null");send(ex,200,"{}");}
                        else if(method.equals("POST")&&resource.equals("/categories/"+cat+"/merge")){check(body.path("sourceCategoryIds").get(0).asText().equals(other.toString()),"merge body");send(ex,200,"{}");}
                        else if(method.equals("POST")&&resource.equals("/categories/"+cat+"/approve")){check(body.path("overrideReason").asText().equals("Reason"),"approve body");send(ex,200,"{}");}
                        else if(method.equals("POST")&&resource.equals("/categories/"+cat+"/archive")){ex.sendResponseHeaders(204,-1);ex.close();}
                        else throw new AssertionError(method+" "+resource);
                    }
                }
            }catch(Throwable e){failure.set(e);send(ex,500,"{}");}
        });server.start();
        try{
            var auth=new AuthClient();var s=auth.login(new ServerAddress("127.0.0.1",server.getAddress().getPort()),false,"fixture",false).join().session();var api=new CategoryClient(auth,s,tour);
            check(api.verify().join(),"active");api.setup().join();
            var p=new Parameters("Fixture","MALE",12,13,"GUP_6","DAN_1",null,new BigDecimal("40"),null);
            api.replace(discipline,new RuleSet(List.of(p))).join();api.preview().join();api.total().join();check(api.generate().join().path("assignedEntries").asInt()==4,"generate");
            api.create(new CategoryInput(discipline,p,null)).join();api.assign(entry,new AssignmentInput(null,null)).join();
            api.merge(cat,new MergeInput(List.of(other),p,"Reason")).join();api.approve(cat,new ApprovalInput("Reason")).join();api.archive(cat).join();
            if(failure.get()!=null)throw new AssertionError(failure.get());
            check(calls.size()==12,"all operations");
            System.out.println("CategoryClientSelfTest passed");
        }finally{server.stop(0);}
    }
    private static void send(HttpExchange ex,int status,String text)throws java.io.IOException{byte[] bytes=text.getBytes(StandardCharsets.UTF_8);ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(status,bytes.length);try(var out=ex.getResponseBody()){out.write(bytes);}}
    private static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
}
