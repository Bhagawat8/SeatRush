package app.seatrush.admin;

import jakarta.validation.Valid;
import java.security.Principal;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import static app.seatrush.admin.EventManager.*;

@RestController
@RequestMapping("/api/admin")
class AdminController {
    private final Dashboard dashboard;
    private final EventManager events;

    AdminController(Dashboard dashboard, EventManager events) {
        this.dashboard = dashboard;
        this.events = events;
    }

    @GetMapping("/overview")
    Dashboard.Snapshot overview() { return dashboard.snapshot(); }

    @PostMapping("/venues")
    Map<String,String> venue(@Valid @RequestBody Venue input) {
        return Map.of("slug", events.addVenue(input));
    }

    @PostMapping("/events")
    @ResponseStatus(HttpStatus.CREATED)
    Change create(@Valid @RequestBody Details input, Principal actor) {
        return events.create(input, actor.getName());
    }

    @PutMapping("/events/{slug}")
    Change edit(@PathVariable String slug, @RequestParam int revision, @Valid @RequestBody Details input,
                Principal actor) {
        return events.edit(slug, revision, input, actor.getName());
    }

    @PutMapping("/events/{slug}/visibility")
    Change publish(@PathVariable String slug, @RequestParam int revision, @RequestParam boolean live, Principal actor) {
        return events.publish(slug, revision, live, actor.getName());
    }

    @PostMapping("/events/{slug}/shows")
    Change schedule(@PathVariable String slug, @RequestParam int revision, @Valid @RequestBody Schedule input,
                    @RequestParam(defaultValue="1") int repeat, Principal actor) {
        return events.series(slug, revision, input, repeat, actor.getName());
    }

    @DeleteMapping("/events/{slug}/shows/{id}")
    Change remove(@PathVariable String slug, @PathVariable long id, @RequestParam int revision, Principal actor) {
        return events.remove(slug, revision, id, actor.getName());
    }

    @ExceptionHandler(Conflict.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    Map<String, String> conflict(Conflict error) { return Map.of("message", error.getMessage()); }
}
