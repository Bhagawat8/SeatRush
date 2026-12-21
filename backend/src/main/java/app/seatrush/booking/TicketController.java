package app.seatrush.booking;

import java.security.MessageDigest;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
class TicketController {
    private final TicketService tickets;
    private final String key;

    TicketController(TicketService tickets, @Value("${SEATRUSH_GATE_KEY:}") String key) {
        this.tickets = tickets;
        this.key = key;
    }

    record Scan(long showId, String code) {
        @Override public String toString() { return "Scan[redacted]"; }
    }

    @GetMapping("/checkout/{id}/tickets")
    TicketService.Wallet wallet(@PathVariable UUID id, Principal user) {
        return tickets.wallet(id, user.getName());
    }

    private void authorize(String candidate) {
        if (key.isBlank() || key.length() < 32) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        if (candidate == null || !MessageDigest.isEqual(key.getBytes(UTF_8), candidate.getBytes(UTF_8))) {
            throw new ResponseStatusException(FORBIDDEN);
        }
    }

    @GetMapping("/gate/shows")
    List<TicketService.Show> shows(@RequestHeader(value="X-Gate-Key", required=false) String candidate) {
        authorize(candidate);
        return tickets.shows();
    }

    @PostMapping("/gate/scan")
    TicketService.Result scan(@RequestHeader(value="X-Gate-Key", required=false) String candidate,
                              @RequestBody Scan scan, Principal user) {
        authorize(candidate);
        return tickets.scan(scan.showId(), scan.code(), user.getName());
    }
}
