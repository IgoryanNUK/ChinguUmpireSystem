package ru.cus.server;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.util.function.BiFunction;
import static ru.cus.server.MatService.*;
import ru.cus.server.MatService.Queue;

@RestController
@RequestMapping("/api/v1/tournaments/{tournamentId}")
public class MatController {
    private final AccessService auth;private final TournamentService tournaments;private final MatService service;
    MatController(AccessService auth,TournamentService tournaments,MatService service){this.auth=auth;this.tournaments=tournaments;this.service=service;}
    private <T> T run(String token,UUID id,boolean write,BiFunction<JdbcTemplate,TournamentService.Tournament,T> op){return auth.run(token,id,write,AccessPolicy.Scope.CHIEF,null,op);}
    @GetMapping("/mats") public List<Mat> list(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId){return run(token,tournamentId,false,(db,t)->service.list(db));}
    @PostMapping("/mats") @ResponseStatus(HttpStatus.CREATED) public Mat create(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestBody MatInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.SECRETARY,null,(db,t)->service.create(db,body));}
    @GetMapping("/mats/{id}") public Mat get(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){return auth.run(token,tournamentId,false,AccessPolicy.Scope.MAT,id,(db,t)->service.get(db,id));}
    @PutMapping("/mats/{id}") public Mat update(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody MatInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.SECRETARY,null,(db,t)->service.update(db,id,body));}
    @DeleteMapping("/mats/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){auth.run(token,tournamentId,true,AccessPolicy.Scope.SECRETARY,null,(db,t)->{service.delete(db,id);return null;});}
    @GetMapping("/mats/{id}/fights") public FightQueue fights(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){return auth.run(token,tournamentId,false,AccessPolicy.Scope.MAT,id,(db,t)->service.fights(db,t.ageReferenceDate(),id));}
    @PutMapping("/mats/{id}/next-match") public Queue nextMatch(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody NextMatch body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.MAT,id,(db,t)->service.nextMatch(db,id,body));}
    @GetMapping("/mats/{id}/queue") public Queue queue(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){return auth.run(token,tournamentId,false,AccessPolicy.Scope.MAT,id,(db,t)->service.queue(db,id));}
    @PutMapping("/mats/{id}/queue") public Queue order(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody QueueInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.MAT,id,(db,t)->service.order(db,id,body));}
    @PutMapping("/brackets/{id}/assignment") public BracketService.Header assign(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody Assignment body){return run(token,tournamentId,true,(db,t)->service.assign(db,id,body,false));}
    @DeleteMapping("/brackets/{id}/assignment") public BracketService.Header recall(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){return run(token,tournamentId,true,(db,t)->service.recall(db,id));}
    @PostMapping("/brackets/{id}/submit") public BracketService.Header submit(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,id,(db,t)->service.submit(db,id));}
    @PostMapping("/brackets/{id}/reopen") public BracketService.Header reopen(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody Assignment body){return run(token,tournamentId,true,(db,t)->service.assign(db,id,body,true));}
    @ExceptionHandler(ApiException.class) public ResponseEntity<Map<String,String>> apiError(ApiException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason()));}
    @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<Map<String,String>> integrity(DataIntegrityViolationException e){return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message","Data violates a database constraint"));}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class}) public ResponseEntity<Map<String,String>> bad(Exception e){return ResponseEntity.badRequest().body(Map.of("message","Invalid JSON, UUID or enum value"));}
}
