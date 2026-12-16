package ru.cus.server;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import java.util.Map;
import java.util.UUID;
import static ru.cus.server.RegistrationImportService.*;

@RestController
@RequestMapping("/api/v1/tournaments/{tournamentId}/import")
public class RegistrationImportController {
    private final AccessService auth;
    private final TournamentService tournaments;
    private final RegistrationImportService imports;
    RegistrationImportController(AccessService auth,TournamentService tournaments,RegistrationImportService imports) {
        this.auth=auth; this.tournaments=tournaments; this.imports=imports;
    }
    @PostMapping("/preview")
    public Preview preview(@RequestHeader(value="Authorization",required=false) String token,
                           @PathVariable UUID tournamentId,@RequestBody Batch batch) {
        return auth.run(token,tournamentId,false,AccessPolicy.Scope.SECRETARY,null,(db,t)->imports.preview(db,t.ageReferenceDate(),batch));
    }
    @PostMapping("/commit")
    public ResponseEntity<CommitResult> commit(@RequestHeader(value="Authorization",required=false) String token,
                                              @PathVariable UUID tournamentId,@RequestBody Batch batch) {
        CommitResult result=auth.run(token,tournamentId,true,AccessPolicy.Scope.SECRETARY,null,(db,t)->imports.commit(db,t.ageReferenceDate(),batch));
        if (result.committed()) return ResponseEntity.status(HttpStatus.CREATED).body(result);
        boolean conflict=result.preview().rows().stream().flatMap(r->r.issues().stream()).anyMatch(i->
                i.code().equals("EXISTING_ATHLETE") || i.code().equals("DUPLICATE_IN_BATCH") || i.code().startsWith("AMBIGUOUS_"));
        return ResponseEntity.status(conflict?HttpStatus.CONFLICT:HttpStatus.BAD_REQUEST).body(result);
    }
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String,String>> apiError(ApiException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason()));
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String,String>> integrityError(DataIntegrityViolationException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message","Import rolled back: data violates a database constraint"));
    }
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String,String>> badInput(Exception e) {
        return ResponseEntity.badRequest().body(Map.of("message","Invalid JSON, UUID, date or enum value"));
    }
}
