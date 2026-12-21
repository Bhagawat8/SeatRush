package app.seatrush;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class WebRoutes {
    // Explicit routes keep missing assets and unknown API paths out of the SPA.
    @GetMapping({"/", "/events/{slug}", "/events/{slug}/", "/admin", "/bookings", "/gate"})
    String storefront() {
        return "forward:/index.html";
    }
}
