package ru.cus.client.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.*;
import ru.cus.client.config.ServerAddress;
import ru.cus.client.api.RegistryClient.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.net.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

public final class RegistryClientSelfTest {
    public static void main(String[] args)throws Exception{
        String token="fixture_only_0123456789abcdefghijk";UUID tour=UUID.randomUUID(),id=UUID.randomUUID();
        String base="/api/v1/tournaments/"+tour;
        var mapper=new ObjectMapper();var failure=new AtomicReference<Throwable>();var saved=new AtomicInteger();var reject=new AtomicBoolean(true);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1",ex->{
            try{
                String path=ex.getRequestURI().getPath(),method=ex.getRequestMethod();
                if(path.equals("/api/v1/auth/login")){send(ex,200,"{\"token\":\""+token+"\",\"role\":\"SECRETARY\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");return;}
                check(("Bearer "+token).equals(ex.getRequestHeaders().getFirst("Authorization")),"authorization");
                if(path.equals("/api/v1/auth/me")){send(ex,200,"{\"role\":\"SECRETARY\",\"tournamentId\":\""+tour+"\",\"expiresAt\":\"2099-12-31T12:00:00Z\"}");return;}
                if(path.equals("/api/v1/tournaments/active")){send(ex,200,"{\"tournament\":{\"id\":\""+tour+"\",\"name\":\"Fixture\"}}");return;}
                check(path.startsWith(base+"/"),"tournament scope");
                String resource=path.substring(base.length());
                if(resource.startsWith("/import/")){
                    var body=mapper.readTree(ex.getRequestBody());var row=body.path("athletes").get(0);
                    check(row.path("birthDate").asText().equals("2013-03-12")&&row.path("disciplines").get(0).asText().equals("SPARRING")&&row.path("declaredWeight").decimalValue().compareTo(new BigDecimal("43.2"))==0,"import payload");
                    String ok="{\"total\":1,\"valid\":1,\"invalid\":0,\"rows\":[{\"row\":1,\"issues\":[]}]}";
                    if(resource.endsWith("/preview")){send(ex,200,ok);return;}
                    if(reject.get()){send(ex,409,"{\"committed\":false,\"preview\":{\"total\":1,\"valid\":0,\"invalid\":1,\"rows\":[{\"row\":1,\"issues\":[{\"code\":\"EXISTING_ATHLETE\",\"message\":\"duplicate\"}]}]},\"imported\":[]}");return;}
                    saved.incrementAndGet();send(ex,201,"{\"committed\":true,\"preview\":"+ok+",\"imported\":[{\"row\":1,\"athleteId\":\""+id+"\"}]}");return;
                }
                if(resource.equals("/totals")&&method.equals("GET")){
                    var total=mapper.createObjectNode();var category=total.putArray("categories").addObject();
                    category.putObject("category").putObject("parameters").put("name","Юноши 12–13 лет");
                    category.putArray("members").addObject().put("entryId",id.toString());send(ex,200,total.toString());return;
                }
                if(method.equals("GET")){check(Set.of("/athletes","/clubs","/coaches","/entries","/disciplines").contains(resource),"list path");send(ex,200,"[{\"id\":\""+id+"\"}]");return;}
                if(method.equals("DELETE")){check(resource.equals("/clubs/"+id),"delete path");ex.sendResponseHeaders(204,-1);ex.close();return;}
                check(resource.equals("/clubs")||resource.equals("/clubs/"+id),"CRUD path");
                check(mapper.readTree(ex.getRequestBody()).path("name").asText().equals("Чингу"),"CRUD payload");
                send(ex,method.equals("POST")?201:200,"{\"id\":\""+id+"\"}");
            }catch(Throwable e){failure.set(e);send(ex,500,"{}");}
        });server.start();
        try{
            var auth=new AuthClient();var session=auth.login(new ServerAddress("127.0.0.1",server.getAddress().getPort()),false,"fixture",false).join().session();
            var api=new RegistryClient(auth,session,tour);check(api.verify().join(),"active");
            var data=api.load().join();check(data.athletes().size()==1,"registry lists");check("Юноши 12–13 лет".equals(data.categoryByEntry().get(id.toString())),"actual category by entry");
            api.save(Resource.CLUBS,null,new ClubInput("Чингу",null,null)).join();
            api.save(Resource.CLUBS,id,new ClubInput("Чингу",null,null)).join();api.delete(Resource.CLUBS,id).join();
            var row=new ImportRow("Петров","Иван",null,"2013-03-12","MALE","GUP_6",null,new BigDecimal("43.2"),"UNKNOWN","Чингу",null,null,null,List.of("SPARRING"));
            var batch=new Batch(List.of(row));check(api.preview(batch).join().path("invalid").asInt()==0&&saved.get()==0,"preview read-only");
            check(!api.commit(batch).join().path("committed").asBoolean()&&saved.get()==0,"409 row diagnostics");
            reject.set(false);check(api.commit(batch).join().path("committed").asBoolean()&&saved.get()==1,"commit");
            if(failure.get()!=null)throw new AssertionError(failure.get());
            System.out.println("RegistryClientSelfTest passed");
        }finally{server.stop(0);}
    }
    private static void send(HttpExchange ex,int status,String text)throws java.io.IOException{byte[] bytes=text.getBytes(StandardCharsets.UTF_8);ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(status,bytes.length);try(var out=ex.getResponseBody()){out.write(bytes);}}
    private static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
}
