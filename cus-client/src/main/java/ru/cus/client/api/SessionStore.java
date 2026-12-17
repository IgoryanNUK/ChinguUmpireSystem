package ru.cus.client.api;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;
import ru.cus.client.config.ServerAddress;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** One per-user session. Windows DPAPI binds the encrypted record to the OS user.
 * No plaintext fallback, passwords, codes, Preferences entries, or secret diagnostics. */
public final class SessionStore {
    private static final int VERSION=1, MAX_SIZE=16384;
    public record Saved(ServerAddress address,AuthClient.Role role,Instant expiresAt,String token) {
        public Saved {
            Objects.requireNonNull(address);Objects.requireNonNull(role);Objects.requireNonNull(expiresAt);
            if(!address.configured()||token==null||!token.matches("[A-Za-z0-9_-]{20,120}"))
                throw new IllegalArgumentException("Invalid saved session");
        }
        @Override public String toString(){return "SavedSession["+role+", "+address.display()+"]";}
    }
    interface Protector { byte[] protect(byte[] data); byte[] unprotect(byte[] data); }
    private final Path file;
    private final Protector protector;

    public SessionStore() {
        this(defaultPath(),windowsProtector());
    }
    static Protector windowsProtector(){
        return Platform.isWindows()?new Protector() {
            public byte[] protect(byte[] data){return Crypt32Util.cryptProtectData(data,WinCrypt.CRYPTPROTECT_UI_FORBIDDEN);}
            public byte[] unprotect(byte[] data){return Crypt32Util.cryptUnprotectData(data,WinCrypt.CRYPTPROTECT_UI_FORBIDDEN);}
        }:null;
    }
    SessionStore(Path file,Protector protector){this.file=file;this.protector=protector;}
    private static Path defaultPath(){
        String local=System.getenv("LOCALAPPDATA");
        return (local==null||local.isBlank()?Path.of(System.getProperty("user.home"),"AppData","Local"):Path.of(local))
                .resolve("Chingu Umpire System").resolve("session.dat");
    }
    public boolean supported(){return protector!=null;}

    public synchronized Optional<Saved> load() throws IOException {
        if(!supported()||!Files.exists(file))return Optional.empty();
        if(Files.size(file)>MAX_SIZE)throw new IOException("Invalid session file");
        byte[] plain=null;
        try {
            plain=protector.unprotect(Files.readAllBytes(file));
            try(var in=new DataInputStream(new ByteArrayInputStream(plain))) {
                if(in.readInt()!=VERSION)throw new IOException("Unknown session format");
                Saved saved=new Saved(new ServerAddress(in.readUTF(),in.readInt()),AuthClient.Role.valueOf(in.readUTF()),
                        Instant.ofEpochSecond(in.readLong()),in.readUTF());
                if(in.available()!=0)throw new IOException("Invalid session format");
                if(!Instant.now().isBefore(saved.expiresAt())) {clear();return Optional.empty();}
                return Optional.of(saved);
            }
        } catch(RuntimeException|LinkageError e){throw new IOException("Could not decrypt saved session");}
        finally{if(plain!=null)Arrays.fill(plain,(byte)0);}
    }
    public synchronized void save(AuthClient.Workspace workspace) throws IOException {
        if(!supported())return;
        Saved saved=new Saved(workspace.session().address(),workspace.identity().role(),
                workspace.identity().expiresAt(),workspace.session().token());
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(bytes)){
            out.writeInt(VERSION);out.writeUTF(saved.address().host());out.writeInt(saved.address().port());
            out.writeUTF(saved.role().name());out.writeLong(saved.expiresAt().getEpochSecond());out.writeUTF(saved.token());
        }
        byte[] plain=bytes.toByteArray();Path temporary=null;
        try {
            byte[] encrypted=protector.protect(plain);
            if(encrypted.length==0||encrypted.length>MAX_SIZE)throw new IOException("Invalid protected session");
            Files.createDirectories(file.getParent());temporary=Files.createTempFile(file.getParent(),"session-",".tmp");
            Files.write(temporary,encrypted,StandardOpenOption.TRUNCATE_EXISTING);
            try{Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING);}
        }catch(RuntimeException|LinkageError e){throw new IOException("Could not protect saved session");}
        finally{Arrays.fill(plain,(byte)0);if(temporary!=null)Files.deleteIfExists(temporary);}
    }
    public synchronized void clear() throws IOException {if(supported())Files.deleteIfExists(file);}
}
