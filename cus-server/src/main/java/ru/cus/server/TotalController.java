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
import static ru.cus.server.TotalService.*;
import ru.cus.server.RegistryService.Sex;

@RestController
@RequestMapping("/api/v1/tournaments/{tournamentId}")
public class TotalController {
    private final AccessService auth;private final TournamentService tournaments;private final TotalService service;
    TotalController(AccessService auth,TournamentService tournaments,TotalService service) {this.auth=auth;this.tournaments=tournaments;this.service=service;}
    private <T> T run(String token,UUID id,boolean write,BiFunction<JdbcTemplate,TournamentService.Tournament,T> op) {return auth.run(token,id,write,AccessPolicy.Scope.CHIEF,null,op);}
    @GetMapping("/totals")
    public Total total(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestParam(required=false) UUID disciplineId,@RequestParam(required=false) Integer ageMin,@RequestParam(required=false) Integer ageMax,@RequestParam(required=false) Sex sex,@RequestParam(defaultValue="false") boolean includeArchived) {
        return run(token,tournamentId,false,(db,t)->service.totalFiltered(db,t.ageReferenceDate(),new TotalFilter(disciplineId,ageMin,ageMax,sex),includeArchived));
    }
    @PostMapping("/totals/generate")
    public Generation generate(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestParam(required=false) UUID disciplineId,@RequestParam(required=false) Integer ageMin,@RequestParam(required=false) Integer ageMax,@RequestParam(required=false) Sex sex) {
        return run(token,tournamentId,true,(db,t)->service.generateFiltered(db,t.ageReferenceDate(),new TotalFilter(disciplineId,ageMin,ageMax,sex)));
    }
    @GetMapping("/categories/{id}")
    public CategoryView get(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id) {
        return run(token,tournamentId,false,(db,t)->service.get(db,t.ageReferenceDate(),id));
    }
    @PostMapping("/categories") @ResponseStatus(HttpStatus.CREATED)
    public CategoryView create(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestBody CategoryInput body) {
        return run(token,tournamentId,true,(db,t)->service.create(db,t.ageReferenceDate(),body));
    }
    @PutMapping("/categories/{id}")
    public CategoryView edit(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody CategoryInput body) {
        return run(token,tournamentId,true,(db,t)->service.edit(db,t.ageReferenceDate(),id,body));
    }
    @PutMapping("/totals/entries/{entryId}")
    public Total assign(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID entryId,@RequestBody AssignmentInput body) {
        return run(token,tournamentId,true,(db,t)->service.assign(db,t.ageReferenceDate(),entryId,body));
    }
    @PostMapping("/categories/{id}/merge")
    public CategoryView merge(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody MergeInput body) {
        return run(token,tournamentId,true,(db,t)->service.merge(db,t.ageReferenceDate(),id,body));
    }
    @PostMapping("/categories/{id}/archive") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id) {
        run(token,tournamentId,true,(db,t)->{service.archive(db,id);return null;});
    }
    @PutMapping("/categories/{id}/name")
    public CategoryView rename(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody RenameInput body) {
        return run(token,tournamentId,true,(db,t)->service.rename(db,t.ageReferenceDate(),id,body));
    }
    @PostMapping("/categories/{id}/remove")
    public Total remove(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id) {
        return run(token,tournamentId,true,(db,t)->service.remove(db,t.ageReferenceDate(),id));
    }
    @PostMapping("/categories/{id}/approve")
    public Revision approve(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@RequestBody(required=false) ApprovalInput body) {
        return run(token,tournamentId,true,(db,t)->service.approve(db,t.ageReferenceDate(),id,body));
    }
    @PostMapping("/totals/approve")
    public List<Revision> approveBatch(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@RequestBody BatchApprovalInput body) {
        return run(token,tournamentId,true,(db,t)->service.approveBatch(db,t.ageReferenceDate(),body));
    }
    @GetMapping("/categories/{id}/revisions")
    public List<Revision> revisions(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id) {
        return run(token,tournamentId,false,(db,t)->service.revisions(db,id));
    }
    @GetMapping("/categories/{id}/revisions/{revisionId}")
    public Revision revision(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID tournamentId,@PathVariable UUID id,@PathVariable UUID revisionId) {
        return run(token,tournamentId,false,(db,t)->service.revision(db,id,revisionId));
    }
    @ExceptionHandler(ApiException.class) public ResponseEntity<Map<String,String>> apiError(ApiException e) {return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason()));}
    @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<Map<String,String>> integrity(DataIntegrityViolationException e) {return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message","Data violates a database constraint"));}
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class}) public ResponseEntity<Map<String,String>> bad(Exception e) {return ResponseEntity.badRequest().body(Map.of("message","Invalid JSON, UUID or enum value"));}
}

