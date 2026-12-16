package ru.cus.server;

import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import static ru.cus.server.AccessService.*;

@RestController
@RequestMapping("/api/v1")
public class AccessController {
    private final AccessService access;
    AccessController(AccessService access){this.access=access;}
    @PostMapping("/auth/code-login")
    public ResponseEntity<CodeSession> login(@RequestBody CodeInput body){return ResponseEntity.ok().header("Cache-Control","no-store").body(access.login(body));}
    @GetMapping("/auth/me")
    public Identity me(@RequestHeader(value="Authorization",required=false) String token){return access.me(token);}
    @GetMapping("/tournaments/{tournamentId}/access-grants")
    public List<Grant> grants(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId){return access.grants(token,tournamentId);}
    @PostMapping("/tournaments/{tournamentId}/access-grants")
    public ResponseEntity<CreatedGrant> create(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestBody GrantInput body){return ResponseEntity.status(HttpStatus.CREATED).header("Cache-Control","no-store").body(access.create(token,tournamentId,body));}
    @DeleteMapping("/tournaments/{tournamentId}/access-grants/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){access.revoke(token,tournamentId,id);}
    @PostMapping("/tournaments/{tournamentId}/mats/{id}/control")
    public Control control(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody(required=false) ControlInput body){return access.control(token,tournamentId,id,body);}
    @DeleteMapping("/tournaments/{tournamentId}/mats/{id}/control") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){access.release(token,tournamentId,id);}
    @ExceptionHandler(ApiException.class) public ResponseEntity<Map<String,String>> apiError(ApiException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason()));}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class}) public ResponseEntity<Map<String,String>> bad(Exception e){return ResponseEntity.badRequest().body(Map.of("message","Invalid JSON, UUID or enum value"));}
}
