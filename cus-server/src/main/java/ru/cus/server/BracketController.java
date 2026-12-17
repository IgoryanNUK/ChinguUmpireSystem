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
import static ru.cus.server.BracketService.*;


@RestController
@RequestMapping("/api/v1/tournaments/{tournamentId}")
public class BracketController {
    private final AccessService auth;private final TournamentService tournaments;private final BracketService service;
    BracketController(AccessService auth,TournamentService tournaments,BracketService service) {this.auth=auth;this.tournaments=tournaments;this.service=service;}
    private <T> T run(String token,UUID id,boolean write,BiFunction<JdbcTemplate,TournamentService.Tournament,T> op) {return auth.run(token,id,write,AccessPolicy.Scope.CHIEF,null,op);}
    @GetMapping("/bracket-settings")
    public Settings settings(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId){return run(token,tournamentId,false,(db,t)->service.settings(db));}
    @PutMapping("/bracket-settings")
    public Settings settings(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestBody Settings body){return run(token,tournamentId,true,(db,t)->service.settings(db,body));}
    @GetMapping("/brackets")
    public List<Header> list(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestParam(required=false) UUID categoryId,@RequestParam(required=false) UUID disciplineId,@RequestParam(required=false) Integer ageMin,@RequestParam(required=false) Integer ageMax,
                            @RequestParam(required=false) RegistryService.Sex sex,@RequestParam(required=false) Status status,
                            @RequestParam(required=false) BracketEngine.Format format,@RequestParam(defaultValue="false") boolean includeCancelled,@RequestParam(required=false) UUID matId,@RequestParam(required=false) Boolean assigned){
        return auth.bracketList(token,tournamentId,matId,assigned,(db,scopedMat)->service.list(db,new BracketFilter(categoryId,disciplineId,ageMin,ageMax,sex,status,format,includeCancelled,scopedMat,assigned)));
    }
    @GetMapping("/brackets/{id}")
    public View get(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){return auth.run(token,tournamentId,false,AccessPolicy.Scope.BRACKET,id,(db,t)->service.get(db,t.ageReferenceDate(),id));}
    @PostMapping("/categories/{id}/draw") @ResponseStatus(HttpStatus.CREATED)
    public View draw(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody(required=false) DrawInput body){return run(token,tournamentId,true,(db,t)->service.draw(db,t.ageReferenceDate(),id,body));}
    @PostMapping("/brackets/draw") @ResponseStatus(HttpStatus.CREATED)
    public List<Header> drawBatch(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestBody DrawBatchInput body){return run(token,tournamentId,true,(db,t)->service.drawBatch(db,t.ageReferenceDate(),body));}
    @PutMapping("/brackets/{id}/slots")
    public View slots(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody SlotsInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,id,(db,t)->service.slots(db,t.ageReferenceDate(),id,body));}
    @PostMapping("/brackets/{id}/swap")
    public View swap(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody SwapInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,id,(db,t)->service.swap(db,t.ageReferenceDate(),id,body));}
    @PostMapping("/brackets/{id}/matches/{matchId}/corners")
    public View corners(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@PathVariable UUID matchId){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,id,(db,t)->service.corners(db,t.ageReferenceDate(),id,matchId));}
    @PutMapping("/brackets/{id}/order")
    public View order(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody OrderInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,id,(db,t)->service.order(db,t.ageReferenceDate(),id,body));}
    @PostMapping("/brackets/{id}/cancel")
    public View cancel(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id){return run(token,tournamentId,true,(db,t)->service.cancel(db,t.ageReferenceDate(),id));}
    @ExceptionHandler(ApiException.class) public ResponseEntity<Map<String,String>> apiError(ApiException e) {return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason()));}
    @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<Map<String,String>> integrity(DataIntegrityViolationException e) {return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message","Data violates a database constraint"));}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class}) public ResponseEntity<Map<String,String>> bad(Exception e) {return ResponseEntity.badRequest().body(Map.of("message","Invalid JSON, UUID or enum value"));}
}

