package ru.cus.server;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.jdbc.core.JdbcTemplate;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import ru.cus.server.RegistryService.*;

@RestController
@RequestMapping("/api/v1/tournaments/{tournamentId}")
public class RegistryController {
    private final AccessService auth;
    private final TournamentService tournaments;
    private final RegistryService registry;
    RegistryController(AccessService auth, TournamentService tournaments, RegistryService registry) {
        this.auth = auth; this.tournaments = tournaments; this.registry = registry;
    }
    private <T> T run(String token, UUID tournamentId, boolean write,
            BiFunction<JdbcTemplate,TournamentService.Tournament,T> operation) {
        return auth.run(token,tournamentId,write,write?AccessPolicy.Scope.SECRETARY:AccessPolicy.Scope.CHIEF,null,operation);
    }

    @GetMapping("/clubs")
    public List<Club> clubs(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId) {
        return run(token,tournamentId,false,(db,t)->registry.clubs(db));
    }
    @GetMapping("/clubs/{id}")
    public Club club(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id) {
        return run(token,tournamentId,false,(db,t)->registry.club(db,id));
    }
    @PostMapping("/clubs") @ResponseStatus(HttpStatus.CREATED)
    public Club createClub(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @RequestBody ClubInput input) {
        return run(token,tournamentId,true,(db,t)->registry.saveClub(db,null,input));
    }
    @PutMapping("/clubs/{id}")
    public Club updateClub(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id, @RequestBody ClubInput input) {
        return run(token,tournamentId,true,(db,t)->registry.saveClub(db,id,input));
    }
    @DeleteMapping("/clubs/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteClub(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id) {
        run(token,tournamentId,true,(db,t)->{registry.deleteClub(db,id); return null;});
    }

    @GetMapping("/coaches")
    public List<Coach> coaches(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId) {
        return run(token,tournamentId,false,(db,t)->registry.coaches(db));
    }
    @GetMapping("/coaches/{id}")
    public Coach coach(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id) {
        return run(token,tournamentId,false,(db,t)->registry.coach(db,id));
    }
    @PostMapping("/coaches") @ResponseStatus(HttpStatus.CREATED)
    public Coach createCoach(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @RequestBody CoachInput input) {
        return run(token,tournamentId,true,(db,t)->registry.saveCoach(db,null,input));
    }
    @PutMapping("/coaches/{id}")
    public Coach updateCoach(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id, @RequestBody CoachInput input) {
        return run(token,tournamentId,true,(db,t)->registry.saveCoach(db,id,input));
    }
    @DeleteMapping("/coaches/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCoach(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id) {
        run(token,tournamentId,true,(db,t)->{registry.deleteCoach(db,id); return null;});
    }

    @GetMapping("/athletes")
    public List<Athlete> athletes(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @RequestParam(required=false) UUID clubId) {
        return run(token,tournamentId,false,(db,t)->registry.athletes(db,t.ageReferenceDate(),clubId));
    }
    @GetMapping("/athletes/{id}")
    public Athlete athlete(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id) {
        return run(token,tournamentId,false,(db,t)->registry.athlete(db,t.ageReferenceDate(),id));
    }
    @PostMapping("/athletes") @ResponseStatus(HttpStatus.CREATED)
    public Athlete createAthlete(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @RequestBody AthleteInput input) {
        return run(token,tournamentId,true,(db,t)->registry.saveAthlete(db,t.ageReferenceDate(),null,input));
    }
    @PutMapping("/athletes/{id}")
    public Athlete updateAthlete(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id, @RequestBody AthleteInput input) {
        return run(token,tournamentId,true,(db,t)->registry.saveAthlete(db,t.ageReferenceDate(),id,input));
    }
    @DeleteMapping("/athletes/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAthlete(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id) {
        run(token,tournamentId,true,(db,t)->{registry.deleteAthlete(db,id); return null;});
    }

    @GetMapping("/entries")
    public List<Entry> entries(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @RequestParam(required=false) UUID athleteId, @RequestParam(required=false) UUID disciplineId) {
        return run(token,tournamentId,false,(db,t)->registry.entries(db,athleteId,disciplineId));
    }
    @GetMapping("/entries/{id}")
    public Entry entry(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id) {
        return run(token,tournamentId,false,(db,t)->registry.entry(db,id));
    }
    @PostMapping("/entries") @ResponseStatus(HttpStatus.CREATED)
    public Entry createEntry(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @RequestBody EntryInput input) {
        return run(token,tournamentId,true,(db,t)->registry.createEntry(db,input));
    }
    @PutMapping("/entries/{id}")
    public Entry updateEntry(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id, @RequestBody EntryUpdate input) {
        return run(token,tournamentId,true,(db,t)->registry.updateEntry(db,id,input));
    }
    @DeleteMapping("/entries/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEntry(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId, @PathVariable UUID id) {
        run(token,tournamentId,true,(db,t)->{registry.deleteEntry(db,id); return null;});
    }

    @GetMapping("/disciplines")
    public List<TournamentService.Discipline> disciplines(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID tournamentId) {
        return auth.run(token,tournamentId,false,AccessPolicy.Scope.AUTHENTICATED,null,(db,t)->registry.disciplines(db));
    }
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String,String>> apiError(ApiException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason()));
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String,String>> integrityError(DataIntegrityViolationException e) {
        Throwable cause = e.getMostSpecificCause();
        String state = cause instanceof SQLException sql ? sql.getSQLState() : "";
        String message = "23505".equals(state) ? "Record already exists" : "23503".equals(state)
                ? "Referenced record is missing or still in use" : "Data violates a database constraint";
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message",message));
    }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String,String>> badInput(Exception e) {
        return ResponseEntity.badRequest().body(Map.of("message","Invalid JSON, UUID, date or enum value"));
    }
}
