package app.seatrush.booking;


import java.security.Principal;
import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;


import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
class TicketController {
    private final TicketService tickets;
    TicketController(TicketService tickets) { this.tickets = tickets; }

    record Scan(long showId, String code) {
        @Override public String toString() { return "Scan[redacted]"; }
    }

    @GetMapping("/checkout/{id}/tickets")
    TicketService.Wallet wallet(@PathVariable UUID id, Principal user) {
        return tickets.wallet(id, user.getName());
    }

    @GetMapping("/gate/shows")
    List<TicketService.Show> shows() {
        return tickets.shows();
    }

    @PostMapping("/gate/scan")
    TicketService.Result scan(
                              @RequestBody Scan scan, Principal user) {
        return tickets.scan(scan.showId(), scan.code(), user.getName());
    }
}
