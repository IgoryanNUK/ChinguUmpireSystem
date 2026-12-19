package ru.cus.server;

import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;
import static ru.cus.server.AccessPolicy.*;

@Service
public class AccessService {
    private final AdminAuth admin;
    private final TournamentService tournaments;
    private static final SecureRandom RANDOM = new SecureRandom();
    private Instant blockedUntil = Instant.EPOCH;
    private int failures;
    AccessService(AdminAuth admin,TournamentService tournaments){this.admin=admin;this.tournaments=tournaments;}
    public record GrantInput(Role role,UUID matId,String label,Integer validHours) {}
    public record Grant(UUID id,Role role,UUID matId,String label,OffsetDateTime createdAt,OffsetDateTime expiresAt,OffsetDateTime revokedAt) {}
    public record CreatedGrant(Grant grant,String code) {}
    public record CodeInput(String code,Boolean replaceExisting) {}
    public record Identity(Role role,UUID tournamentId,UUID matId,UUID sessionId,Instant expiresAt) {}
    public record CodeSession(String token,Role role,UUID tournamentId,UUID matId,UUID sessionId,Instant expiresAt) {}
    private record Principal(Identity identity,UUID grantId) {}
    private record Owner(UUID sessionId,Role role) {}
    public record ControlInput(Boolean replaceExisting) {}
    public record Control(UUID matId,UUID sessionId,Role role) {}
    private static final RowMapper<Grant> GRANT=(r,i)->new Grant(r.getObject(1,UUID.class),Role.valueOf(r.getString(2)),r.getObject(3,UUID.class),r.getString(4),r.getObject(5,OffsetDateTime.class),r.getObject(6,OffsetDateTime.class),r.getObject(7,OffsetDateTime.class));
    private static final String GRANT_COLS="id,role::text,mat_id,label,created_at,expires_at,revoked_at";
    private static <T> T tx(JdbcTemplate db,Supplier<T> op){return new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource()))).execute(s->op.get());}
    static String newCode(){return String.format(Locale.ROOT,"%06d",RANDOM.nextInt(1_000_000));}
    static String normalizeCode(String input){if(input==null||input.length()>64)return null;String s=input.strip();return s.matches("[0-9]{6}")?s:null;}
    static String uniqueCode(Supplier<String> generator,Predicate<String> exists){
        for(int i=0;i<1000;i++){String code=generator.get();if(!exists.test(code))return code;}
        throw ApiException.conflict("Could not allocate a unique access code; retry or create a new tournament");
    }
    private static ApiException unauthorized(){return new ApiException(HttpStatus.UNAUTHORIZED,"Invalid or expired credentials");}
    private static String bearer(String token){if(token==null||!token.startsWith("Bearer ")||token.length()>128||token.length()<8)throw unauthorized();return token.substring(7);}
    private Principal principal(JdbcTemplate db,UUID tournamentId,String token){
        if(admin.isSecretary(token)){
            var ids=db.query("SELECT id FROM access_sessions WHERE grant_id IS NULL AND token_hash=? AND activation_id=? AND revoked_at IS NULL AND expires_at>now()",(r,i)->r.getObject(1,UUID.class),Passwords.tokenHash(bearer(token)),tournaments.activationId());
            return new Principal(new Identity(Role.SECRETARY,tournamentId,null,ids.isEmpty()?null:ids.getFirst(),admin.sessionExpiry(token)),null);
        }
        var rows=db.query("""
            SELECT s.id,s.grant_id,g.role::text,g.mat_id,s.expires_at
            FROM access_sessions s JOIN access_grants g ON g.id=s.grant_id
            LEFT JOIN mats m ON m.id=g.mat_id
            WHERE s.token_hash=? AND s.activation_id=? AND s.revoked_at IS NULL AND s.expires_at>now()
              AND g.revoked_at IS NULL AND g.expires_at>now()
              AND (g.role='CHIEF_JUDGE' OR (m.enabled AND m.controller_session_id=s.id))
            """,(r,i)->new Principal(new Identity(Role.valueOf(r.getString(3)),tournamentId,r.getObject(4,UUID.class),r.getObject(1,UUID.class),r.getObject(5,OffsetDateTime.class).toInstant()),r.getObject(2,UUID.class)),Passwords.tokenHash(bearer(token)),tournaments.activationId());
        if(rows.isEmpty())throw unauthorized();return rows.getFirst();
    }
    private Owner owner(JdbcTemplate db,UUID mat){
        var rows=db.query("""
            SELECT s.id,coalesce(g.role::text,'SECRETARY') FROM mats m JOIN access_sessions s ON s.id=m.controller_session_id
            LEFT JOIN access_grants g ON g.id=s.grant_id
            WHERE m.id=? AND m.enabled AND s.activation_id=? AND s.revoked_at IS NULL AND s.expires_at>now()
              AND (s.grant_id IS NULL OR (g.revoked_at IS NULL AND g.expires_at>now()))
            """,(r,i)->new Owner(r.getObject(1,UUID.class),Role.valueOf(r.getString(2))),mat,tournaments.activationId());
        return rows.isEmpty()?null:rows.getFirst();
    }
    private void revokeSession(JdbcTemplate db,UUID session){
        db.update("UPDATE access_sessions SET revoked_at=coalesce(revoked_at,now()) WHERE id=?",session);
        db.update("UPDATE mats SET controller_session_id=NULL WHERE controller_session_id=?",session);
    }
    private UUID sessionId(JdbcTemplate db,Identity p,String token){
        if(p.sessionId()!=null)return p.sessionId();
        if(p.role()!=Role.SECRETARY)throw unauthorized();
        UUID id=UUID.randomUUID();db.update("INSERT INTO access_sessions(id,grant_id,activation_id,token_hash,expires_at) VALUES (?,NULL,?,?,?)",id,tournaments.activationId(),Passwords.tokenHash(bearer(token)),OffsetDateTime.ofInstant(p.expiresAt(),ZoneOffset.UTC));return id;
    }
    private Control claim(JdbcTemplate db,Identity p,String token,UUID mat,boolean replace){
        if(db.query("SELECT id FROM mats WHERE id=? AND enabled",(r,i)->r.getObject(1,UUID.class),mat).isEmpty())throw ApiException.conflict("Enabled mat required");
        var existing=owner(db,mat);
        if(existing!=null&&!Objects.equals(existing.sessionId(),p.sessionId())){
            if(!replace)throw ApiException.conflict("Mat already controlled; explicitly take control before changing bouts");
            if(p.role()==Role.CHIEF_JUDGE&&existing.role()==Role.SECRETARY)throw new ApiException(HttpStatus.FORBIDDEN,"Secretary must release this mat first");
            if(existing.role()==Role.ARBITER)revokeSession(db,existing.sessionId());
        }
        UUID sid=sessionId(db,p,token);db.update("UPDATE mats SET controller_session_id=? WHERE id=?",sid,mat);return new Control(mat,sid,p.role());
    }
    Control control(String token,UUID id,UUID mat,ControlInput body){return run(token,id,true,Scope.CHIEF,null,(db,t)->tx(db,()->claim(db,principal(db,id,token).identity(),token,mat,body!=null&&Boolean.TRUE.equals(body.replaceExisting()))));}
    void release(String token,UUID id,UUID mat){run(token,id,true,Scope.CHIEF,null,(db,t)->tx(db,()->{
        var p=principal(db,id,token).identity();var o=owner(db,mat);if(o==null)return null;
        if(!Objects.equals(o.sessionId(),p.sessionId())&&p.role()!=Role.SECRETARY)throw new ApiException(HttpStatus.FORBIDDEN,"Mat belongs to another controller");
        if(o.role()==Role.ARBITER)revokeSession(db,o.sessionId());else db.update("UPDATE mats SET controller_session_id=NULL WHERE id=?",mat);return null;
    }));}
    <T> T run(String token,UUID id,boolean write,Scope scope,UUID resource,BiFunction<JdbcTemplate,TournamentService.Tournament,T> op){
        return tournaments.withActive(id,write,(db,t)->{var p=principal(db,id,token).identity();UUID mat=resource;
            if((scope==Scope.BRACKET||scope==Scope.RECOVERY)&&(p.role()==Role.ARBITER||write)){var ids=db.query("SELECT mat_id FROM brackets WHERE id=?",(r,i)->r.getObject(1,UUID.class),resource);mat=ids.isEmpty()?null:ids.getFirst();}
            authorize(p.role(),scope,p.matId(),mat);
            if(write&&scope==Scope.BRACKET&&p.role()!=Role.ARBITER&&mat!=null){UUID target=mat;return tx(db,()->{Control claimed=claim(db,p,token,target,false);T result=op.apply(db,t);releaseIdleSeniorControl(db,target,claimed.sessionId());return result;});}
            return op.apply(db,t);});
    }
    /** Temporary senior control lasts while a bout is running; never release another session. */
    static void releaseIdleSeniorControl(JdbcTemplate db,UUID mat,UUID session){
        db.update("""
            UPDATE mats SET controller_session_id=NULL WHERE id=? AND controller_session_id=?
            AND NOT EXISTS (SELECT 1 FROM brackets b JOIN matches m ON m.bracket_id=b.id WHERE b.mat_id=? AND m.status='IN_PROGRESS')
            """,mat,session,mat);
    }
    <T> T bracketList(String token,UUID id,UUID requestedMat,Boolean assigned,BiFunction<JdbcTemplate,UUID,T> op){
        return tournaments.withActive(id,false,(db,t)->{var p=principal(db,id,token).identity();UUID mat=requestedMat;
            if(p.role()==Role.ARBITER){mat=p.matId();if(Boolean.FALSE.equals(assigned)||requestedMat!=null&&!requestedMat.equals(mat))throw new ApiException(HttpStatus.FORBIDDEN,"Access denied for this mat");}
            authorize(p.role(),Scope.LIST,p.matId(),mat);return op.apply(db,mat);});
    }
    List<Grant> grants(String token,UUID id){return run(token,id,false,Scope.SECRETARY,null,(db,t)->db.query("SELECT "+GRANT_COLS+" FROM access_grants ORDER BY created_at DESC",GRANT));}
    CreatedGrant create(String token,UUID id,GrantInput body){return run(token,id,true,Scope.SECRETARY,null,(db,t)->tx(db,()->{
        if(body==null||body.role()==null||body.role()==Role.SECRETARY||((body.role()==Role.ARBITER)!=(body.matId()!=null)))throw ApiException.bad("Choose CHIEF_JUDGE without matId or ARBITER with matId");
        if(body.matId()!=null&&db.query("SELECT id FROM mats WHERE id=? AND enabled",(r,i)->r.getObject(1,UUID.class),body.matId()).isEmpty())throw ApiException.bad("Enabled mat required");
        int hours=body.validHours()==null?24:body.validHours();if(hours<1||hours>168)throw ApiException.bad("validHours must be 1..168");
        String label=body.label()==null?body.role().name():body.label().strip();if(label.isEmpty()||label.length()>120)throw ApiException.bad("Label must contain 1..120 characters");
        String code=uniqueCode(AccessService::newCode,c->!db.query("SELECT id FROM access_grants WHERE code_hash=?",(r,i)->r.getObject(1,UUID.class),admin.codeHash(c)).isEmpty());UUID grant=UUID.randomUUID();db.update("INSERT INTO access_grants(id,role,mat_id,label,code_hash,expires_at) VALUES (?,?::access_role,?,?,?,?)",grant,body.role().name(),body.matId(),label,admin.codeHash(code),OffsetDateTime.now(ZoneOffset.UTC).plusHours(hours));
        return new CreatedGrant(db.query("SELECT "+GRANT_COLS+" FROM access_grants WHERE id=?",GRANT,grant).getFirst(),code);
    }));}
    void revoke(String token,UUID id,UUID grant){run(token,id,true,Scope.SECRETARY,null,(db,t)->tx(db,()->{
        if(db.update("UPDATE access_grants SET revoked_at=coalesce(revoked_at,now()) WHERE id=?",grant)==0)throw new ApiException(HttpStatus.NOT_FOUND,"Grant not found");
        db.update("UPDATE access_sessions SET revoked_at=coalesce(revoked_at,now()) WHERE grant_id=?",grant);
        db.update("UPDATE mats SET controller_session_id=NULL WHERE controller_session_id IN (SELECT id FROM access_sessions WHERE grant_id=?)",grant);return null;
    }));}
    CodeSession login(CodeInput body){synchronized(tournaments){
        if(Instant.now().isBefore(blockedUntil))throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"Too many code attempts");
        String code=normalizeCode(body==null?null:body.code());var active=tournaments.active();if(active==null||code==null){failed();throw unauthorized();}
        return tournaments.withActive(active.id(),true,(db,t)->tx(db,()->{
            var rows=db.query("SELECT "+GRANT_COLS+" FROM access_grants WHERE code_hash=? AND revoked_at IS NULL AND expires_at>now()",GRANT,admin.codeHash(code));
            if(rows.isEmpty()){failed();throw unauthorized();}var g=rows.getFirst();failures=0;
            if(g.matId()!=null&&db.query("SELECT id FROM mats WHERE id=? AND enabled",(r,i)->r.getObject(1,UUID.class),g.matId()).isEmpty())throw new ApiException(HttpStatus.FORBIDDEN,"Mat disabled");
            if(g.matId()!=null){var current=owner(db,g.matId());if(current!=null&&current.role()!=Role.ARBITER)throw ApiException.conflict("Senior controller must release mat first");}
            String condition=g.role()==Role.CHIEF_JUDGE?"g.role='CHIEF_JUDGE'":"g.mat_id=?";
            var args=new ArrayList<Object>();args.add(tournaments.activationId());if(g.matId()!=null)args.add(g.matId());
            var old=db.query("SELECT s.id FROM access_sessions s JOIN access_grants g ON g.id=s.grant_id WHERE s.activation_id=? AND s.revoked_at IS NULL AND s.expires_at>now() AND g.revoked_at IS NULL AND g.expires_at>now() AND "+condition,(r,i)->r.getObject(1,UUID.class),args.toArray());
            if(!old.isEmpty()&&!Boolean.TRUE.equals(body.replaceExisting()))throw ApiException.conflict("Role or mat already controlled; confirm replaceExisting");
            for(UUID sid:old)revokeSession(db,sid);
            UUID session=UUID.randomUUID();String token=Passwords.token();Instant expiry=Instant.now().plus(Duration.ofHours(12));if(g.expiresAt().toInstant().isBefore(expiry))expiry=g.expiresAt().toInstant();
            db.update("INSERT INTO access_sessions(id,grant_id,activation_id,token_hash,expires_at) VALUES (?,?,?,?,?)",session,g.id(),tournaments.activationId(),Passwords.tokenHash(token),OffsetDateTime.ofInstant(expiry,ZoneOffset.UTC));
            if(g.matId()!=null)db.update("UPDATE mats SET controller_session_id=? WHERE id=?",session,g.matId());
            return new CodeSession(token,g.role(),t.id(),g.matId(),session,expiry);
        }));
    }}
    private void failed(){if(++failures>=5){blockedUntil=Instant.now().plusSeconds(60);failures=0;}}
    private void clearSecretarySessions(){var t=tournaments.active();if(t!=null)tournaments.withActive(t.id(),false,(db,a)->tx(db,()->{db.update("UPDATE mats SET controller_session_id=NULL WHERE controller_session_id IN (SELECT id FROM access_sessions WHERE grant_id IS NULL)");db.update("UPDATE access_sessions SET revoked_at=coalesce(revoked_at,now()) WHERE grant_id IS NULL AND revoked_at IS NULL");return null;}));}
    AdminAuth.Session loginSecretary(String password){synchronized(tournaments){var session=admin.login(password);clearSecretarySessions();return session;}}
    Identity me(String token){synchronized(tournaments){var t=tournaments.active();if(t==null){if(admin.isSecretary(token))return new Identity(Role.SECRETARY,null,null,null,admin.sessionExpiry(token));throw unauthorized();}return tournaments.withActive(t.id(),false,(db,a)->principal(db,a.id(),token).identity());}}
    void logout(String token){synchronized(tournaments){if(admin.isSecretary(token)){clearSecretarySessions();admin.logout(token);return;}var t=tournaments.active();if(t==null)throw unauthorized();tournaments.withActive(t.id(),false,(db,a)->tx(db,()->{var p=principal(db,a.id(),token).identity();revokeSession(db,p.sessionId());return null;}));}}
    void secretary(String token){var p=me(token);authorize(p.role(),Scope.SECRETARY,null,null);}
}
