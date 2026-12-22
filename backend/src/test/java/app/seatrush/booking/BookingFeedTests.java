package app.seatrush.booking;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class BookingFeedTests {
    @Test
    void capAppliesAcrossShowsAndReservesTomcatConnections() {
        var feed = new BookingFeed();
        for (int i=0; i<6; i++) feed.subscribe(i,"viewer");
        assertEquals(429,assertThrows(ResponseStatusException.class,()->feed.subscribe(7,"viewer")).getStatusCode().value());
        for(int i=6;i<128;i++) feed.subscribe(1,"other-"+i);
        assertThrows(ResponseStatusException.class,()->feed.subscribe(1,"fresh"));
    }
}
