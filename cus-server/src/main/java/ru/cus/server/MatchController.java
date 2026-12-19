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
import static ru.cus.server.MatchService.*;

@RestController
@RequestMapping("/api/v1/tournaments/{tournamentId}")
public class MatchController {
    private final AccessService auth;private final TournamentService tournaments;private final MatchService service;
    MatchController(AccessService auth,TournamentService tournaments,MatchService service){this.auth=auth;this.tournaments=tournaments;this.service=service;}
    private <T> T run(String token,UUID id,boolean write,BiFunction<JdbcTemplate,TournamentService.Tournament,T> op){return auth.run(token,id,write,AccessPolicy.Scope.CHIEF,null,op);}
    @GetMapping("/result-settings")
    public ResultSettings settings(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId){return auth.run(token,tournamentId,false,AccessPolicy.Scope.AUTHENTICATED,null,(db,t)->service.settings(db));}
    @PutMapping("/result-settings")
    public ResultSettings settings(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestBody ResultSettings body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.SECRETARY,null,(db,t)->service.settings(db,body));}
    @GetMapping("/brackets/{bracketId}/matches/{matchId}/attempts")
    public List<Attempt> history(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId,@PathVariable UUID matchId){return auth.run(token,tournamentId,false,AccessPolicy.Scope.BRACKET,bracketId,(db,t)->service.history(db,bracketId,matchId));}
    @PostMapping("/brackets/{bracketId}/matches/{matchId}/attempts") @ResponseStatus(HttpStatus.CREATED)
    public Attempt start(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId,@PathVariable UUID matchId,@RequestBody StartInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,bracketId,(db,t)->service.start(db,t.ageReferenceDate(),bracketId,matchId,body));}
    @PostMapping("/brackets/{bracketId}/matches/{matchId}/attempts/{attemptId}/finish")
    public Attempt finish(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId,@PathVariable UUID matchId,@PathVariable UUID attemptId,@RequestBody FinishInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,bracketId,(db,t)->service.finish(db,bracketId,matchId,attemptId,body));}
    @PostMapping("/brackets/{bracketId}/matches/{matchId}/attempts/{attemptId}/cancel")
    public Attempt cancel(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId,@PathVariable UUID matchId,@PathVariable UUID attemptId){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,bracketId,(db,t)->service.cancel(db,bracketId,matchId,attemptId));}
    @PostMapping("/brackets/{bracketId}/matches/{matchId}/recover")
    public BracketService.View recover(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId,@PathVariable UUID matchId,@RequestBody RecoveryInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.RECOVERY,bracketId,(db,t)->service.recover(db,t.ageReferenceDate(),bracketId,matchId,body));}
    @GetMapping("/brackets/{bracketId}/matches/{matchId}/reset-preview")
    public ResetPreview resetPreview(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId,@PathVariable UUID matchId){return auth.run(token,tournamentId,false,AccessPolicy.Scope.BRACKET,bracketId,(db,t)->service.resetPreview(db,bracketId,matchId));}
    @PostMapping("/brackets/{bracketId}/matches/{matchId}/reset")
    public BracketService.View reset(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId,@PathVariable UUID matchId,@RequestBody ResetInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,bracketId,(db,t)->service.reset(db,t.ageReferenceDate(),bracketId,matchId,body));}
    @PostMapping("/brackets/{bracketId}/matches/{matchId}/correct")
    public Attempt correct(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId,@PathVariable UUID matchId,@RequestBody CorrectInput body){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,bracketId,(db,t)->service.correct(db,t.ageReferenceDate(),bracketId,matchId,body));}
    @GetMapping("/brackets/{bracketId}/results")
    public Summary results(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId){return auth.run(token,tournamentId,false,AccessPolicy.Scope.BRACKET,bracketId,(db,t)->service.summary(db,bracketId));}
    @PostMapping("/brackets/{bracketId}/tiebreak")
    public BracketService.View tiebreak(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID bracketId){return auth.run(token,tournamentId,true,AccessPolicy.Scope.BRACKET,bracketId,(db,t)->service.tiebreak(db,t.ageReferenceDate(),bracketId));}
    @ExceptionHandler(ApiException.class) public ResponseEntity<Map<String,String>> apiError(ApiException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason()));}
    @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<Map<String,String>> integrity(DataIntegrityViolationException e){return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message","Data violates a database constraint"));}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class}) public ResponseEntity<Map<String,String>> bad(Exception e){return ResponseEntity.badRequest().body(Map.of("message","Invalid JSON, UUID or enum value"));}
}
