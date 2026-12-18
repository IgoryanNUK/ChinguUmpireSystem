package ru.cus.client.server;

import com.sun.net.httpserver.HttpServer;
import ru.cus.client.api.ServerHealthClient;
import java.net.*;
import java.nio.file.*;
import java.io.*;
import java.util.jar.*;
import java.util.concurrent.TimeUnit;
import java.util.Comparator;

/** Runs a disposable JDK HTTP server, never PostgreSQL or the real tournament server. */
public final class LocalServerManagerSelfTest {
    public static void main(String[] args) throws Exception {
        Path temporary=Files.createTempDirectory("cus-local-manager-test-");
        System.setProperty("user.home",temporary.toString());
        Path jar=temporary.resolve("fake-server.jar");
        Manifest manifest=new Manifest(); manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION,"1.0"); manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS,FakeServer.class.getName());
        String entry=FakeServer.class.getName().replace('.','/')+".class";
        try (JarOutputStream out=new JarOutputStream(Files.newOutputStream(jar),manifest); InputStream in=FakeServer.class.getClassLoader().getResourceAsStream(entry)) {
            out.putNextEntry(new JarEntry(entry)); in.transferTo(out); out.closeEntry();
        }
        System.setProperty("cus.server.jar",jar.toString());
        int port; try(ServerSocket s=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){ port=s.getLocalPort(); }
        var manager=new LocalServerManager(new ServerHealthClient());
        var config=new LocalServerManager.Config(port,false,"127.0.0.1",5432,"test","test-only", "");
        try {
            var running=manager.start(config).get(60,TimeUnit.SECONDS);
            if(!running.available()||!running.managed()||!running.processAlive()) throw new AssertionError("Not running");
            try { manager.prepareForMaintenance(); throw new AssertionError("Maintenance accepted a running server"); }
            catch(IOException expected) { }
            var reopened=new LocalServerManager(new ServerHealthClient());
            if(!reopened.status().get(8,TimeUnit.SECONDS).managed()) throw new AssertionError("Not recovered");
            var restarted=reopened.restart(config).get(100,TimeUnit.SECONDS);
            if(!restarted.available()||!restarted.managed()) throw new AssertionError("Restart failed");
            var stopped=manager.stop().get(45,TimeUnit.SECONDS);
            if(stopped.available()||stopped.managed()) throw new AssertionError("Stop failed");
            manager.prepareForMaintenance();
            new LocalServerManager.Config(port,false,"",55432,"","","",true);
            try {
                new LocalServerManager.Config(port,false,"",5432,"","","");
                throw new AssertionError("External database accepted missing credentials");
            } catch(IllegalArgumentException expected) { }
            try { manager.stop().join(); throw new AssertionError("Stopped unmanaged process"); }
            catch(java.util.concurrent.CompletionException expected) { }
            var lostReplyConfig=new LocalServerManager.Config(port,false,"127.0.0.1",5432,"lost-reply","test-only", "");
            manager.start(lostReplyConfig).get(60,TimeUnit.SECONDS);
            var lostReplyStopped=manager.stop().get(50,TimeUnit.SECONDS);
            if(lostReplyStopped.available()||lostReplyStopped.managed()||lostReplyStopped.processAlive())throw new AssertionError("Lost reply reconciliation failed");
            var deniedConfig=new LocalServerManager.Config(port,false,"127.0.0.1",5432,"deny-stop","test-only", "");
            manager.start(deniedConfig).get(60,TimeUnit.SECONDS);
            LocalServerManager.StopUnconfirmed failure;
            try{manager.stop().join();throw new AssertionError("Expected unconfirmed stop");}
            catch(java.util.concurrent.CompletionException e){
                if(!(e.getCause() instanceof LocalServerManager.StopUnconfirmed f))throw e;failure=f;
            }
            if(!manager.status().get(8,TimeUnit.SECONDS).processAlive())throw new AssertionError("Must not force automatically");
            var forced=manager.forceStop(failure).get(30,TimeUnit.SECONDS);
            if(forced.available()||forced.managed()||forced.processAlive())throw new AssertionError("Force stop failed");
            manager.start(config).get(60,TimeUnit.SECONDS);
            try{manager.forceStop(failure).join();throw new AssertionError("Must not kill new process");}
            catch(java.util.concurrent.CompletionException expected){}
            manager.stop().get(45,TimeUnit.SECONDS);
            System.out.println("LocalServerManagerSelfTest passed");
        } finally {
            try { manager.stop().get(40,TimeUnit.SECONDS); } catch(Exception ignored) {}
            try(var paths=Files.walk(temporary)) { for(Path path:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path); }
        }
    }
    public static final class FakeServer {
        public static void main(String[] args) throws Exception {
            var server=HttpServer.create(new InetSocketAddress("127.0.0.1",Integer.parseInt(System.getenv("CUS_PORT"))),0);
            server.createContext("/api/v1/health",exchange->{ byte[] bytes="{\"status\":\"UP\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8); exchange.sendResponseHeaders(200,bytes.length); try(var out=exchange.getResponseBody()){out.write(bytes);} });
            server.createContext("/api/v1/local-control/stop",exchange->{
                if(!System.getenv("CUS_LOCAL_CONTROL_TOKEN").equals(exchange.getRequestHeaders().getFirst("X-CUS-Local-Control"))) {exchange.sendResponseHeaders(403,-1);exchange.close();return;}
                if("lost-reply".equals(System.getenv("CUS_DB_USER"))){exchange.close();new Thread(()->{server.stop(0);System.exit(0);}).start();return;}
                if("deny-stop".equals(System.getenv("CUS_DB_USER"))){exchange.sendResponseHeaders(503,-1);exchange.close();return;}
                exchange.sendResponseHeaders(202,-1);exchange.close();new Thread(()->{server.stop(0);System.exit(0);}).start();
            });
            server.start();
        }
    }
}
