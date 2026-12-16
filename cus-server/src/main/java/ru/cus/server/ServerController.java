package ru.cus.server;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class ServerController {
    private final AdminAuth auth;
    private final TournamentService tournaments;
    private final AccessService access;
    ServerController(AdminAuth auth, TournamentService tournaments, AccessService access) { this.auth = auth; this.tournaments = tournaments; this.access=access; }
    public record LoginRequest(String password) {}
    public record ActiveTournament(TournamentService.Tournament tournament) {}
    @GetMapping("/health") public Map<String,String> health() { return Map.of("status", "UP"); }
    @PostMapping("/auth/login") public synchronized AdminAuth.Session login(@RequestBody LoginRequest request) { return access.loginSecretary(request == null ? null : request.password()); }
    @PostMapping("/auth/logout") @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void logout(@RequestHeader(value="Authorization",required=false) String token) { access.logout(token); }
    @GetMapping("/tournaments") public synchronized List<TournamentService.Tournament> list(@RequestHeader(value="Authorization",required=false) String token) { access.secretary(token); return tournaments.list(); }
    @PostMapping("/tournaments") @ResponseStatus(HttpStatus.CREATED)
    public synchronized TournamentService.Tournament create(@RequestHeader(value="Authorization",required=false) String token, @RequestBody TournamentService.CreateRequest request) { access.secretary(token); return tournaments.create(request); }
    @GetMapping("/tournaments/active") public synchronized ActiveTournament active(@RequestHeader(value="Authorization",required=false) String token) { synchronized(tournaments){access.me(token); return new ActiveTournament(tournaments.active());} }
    @GetMapping("/tournaments/{id}") public synchronized TournamentService.Tournament get(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID id) { access.secretary(token); return tournaments.get(id); }
    @PostMapping("/tournaments/{id}/open") public synchronized TournamentService.Tournament open(@RequestHeader(value="Authorization",required=false) String token, @PathVariable UUID id) { access.secretary(token); return tournaments.open(id); }
    @PostMapping("/tournaments/close") @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void close(@RequestHeader(value="Authorization",required=false) String token) { access.secretary(token); tournaments.closeActive(); }
    @GetMapping("/disciplines") public synchronized List<TournamentService.Discipline> disciplines(@RequestHeader(value="Authorization",required=false) String token) { synchronized(tournaments){access.me(token); return tournaments.disciplines();} }
}
