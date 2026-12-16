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
import static ru.cus.server.CategoryRuleService.*;
import static ru.cus.server.CategoryRuleEngine.*;

@RestController
@RequestMapping("/api/v1/tournaments/{tournamentId}")
public class CategoryRuleController {
    private final AccessService auth; private final TournamentService tournaments; private final CategoryRuleService service;
    CategoryRuleController(AccessService auth,TournamentService tournaments,CategoryRuleService service) { this.auth=auth;this.tournaments=tournaments;this.service=service; }
    private <T> T run(String token,UUID id,boolean write,BiFunction<JdbcTemplate,TournamentService.Tournament,T> op) { return auth.run(token,id,write,write?AccessPolicy.Scope.SECRETARY:AccessPolicy.Scope.CHIEF,null,op); }
    @GetMapping("/category-rules")
    public List<Rule> rules(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestParam(required=false) UUID disciplineId,@RequestParam(defaultValue="false") boolean includeRetired) {
        return run(token,tournamentId,false,(db,t)->service.rules(db,disciplineId,includeRetired));
    }
    @PutMapping("/category-rules/{disciplineId}")
    public List<Rule> replace(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID disciplineId,@RequestBody RuleSet body) {
        return run(token,tournamentId,true,(db,t)->service.replace(db,disciplineId,body));
    }
    @GetMapping("/bout-rules")
    public List<BoutRule> boutRules(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestParam(required=false) UUID disciplineId) {
        return run(token,tournamentId,false,(db,t)->service.boutRules(db,disciplineId));
    }
    @PostMapping("/bout-rules/{disciplineId}") @ResponseStatus(HttpStatus.CREATED)
    public BoutRule createBout(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID disciplineId,@RequestBody BoutInput body) {
        return run(token,tournamentId,true,(db,t)->service.createBout(db,disciplineId,body));
    }
    @GetMapping("/distribution/preview")
    public Preview preview(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestParam(required=false) UUID disciplineId) {
        return run(token,tournamentId,false,(db,t)->service.preview(db,t.ageReferenceDate(),disciplineId));
    }
    @ExceptionHandler(ApiException.class) public ResponseEntity<Map<String,String>> apiError(ApiException e) { return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason())); }
    @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<Map<String,String>> integrity(DataIntegrityViolationException e) { return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message","Data violates a database constraint")); }
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class}) public ResponseEntity<Map<String,String>> bad(Exception e) { return ResponseEntity.badRequest().body(Map.of("message","Invalid JSON, UUID or enum value")); }
}
