package ru.cus.server;

import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Secretary-only lifecycle and configuration, serialized with tournament activation. */
@RestController
@RequestMapping("/api/v1/tournaments")
public class TournamentAdministrationController {
    private final TournamentService tournaments;
    private final AccessService access;
    private final TournamentConfigurationService configuration;

    TournamentAdministrationController(TournamentService tournaments, AccessService access, TournamentConfigurationService configuration) {
        this.tournaments=tournaments; this.access=access; this.configuration=configuration;
    }

    @GetMapping("/trash")
    public List<TournamentService.Tournament> trash(@RequestHeader(value="Authorization",required=false) String token) {
        synchronized(tournaments) { access.secretary(token); return tournaments.trash(); }
    }
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID id) {
        synchronized(tournaments) { access.secretary(token); tournaments.delete(id); }
    }
    @PostMapping("/{id}/restore")
    public TournamentService.Tournament restore(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID id) {
        synchronized(tournaments) { access.secretary(token); return tournaments.restoreDeleted(id); }
    }
    @PutMapping("/{id}")
    public TournamentService.Tournament metadata(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID id,
                                                   @RequestBody TournamentService.UpdateRequest body) {
        synchronized(tournaments) { access.secretary(token); return tournaments.updateMetadata(id,body); }
    }
    @GetMapping("/{id}/configuration")
    public TournamentConfigurationService.Configuration configuration(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID id) {
        return access.run(token,id,false,AccessPolicy.Scope.SECRETARY,null,(db,t)->configuration.read(db));
    }
    @PutMapping("/{id}/configuration")
    public TournamentConfigurationService.Configuration configuration(@RequestHeader(value="Authorization",required=false) String token,@PathVariable UUID id,
                                                                      @RequestBody TournamentConfigurationService.Input body) {
        return access.run(token,id,true,AccessPolicy.Scope.SECRETARY,null,(db,t)->configuration.update(db,body));
    }
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String,String>> apiError(ApiException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason()));
    }
    @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String,String>> bad(Exception e) {
        return ResponseEntity.badRequest().body(Map.of("message","Invalid JSON, UUID or enum value"));
    }
}
