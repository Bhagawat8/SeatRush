package app.seatrush;

import org.springframework.stereotype.Controller;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class WebRoutes {
    // Explicit routes keep missing assets and unknown API paths out of the SPA.
    @GetMapping({"/", "/events/{slug}", "/events/{slug}/", "/admin", "/bookings", "/gate", "/about", "/help", "/privacy", "/terms", "/refunds", "/contact", "/reset", "/verify"})
    String storefront() {
        return "forward:/index.html";
    }
}

@ControllerAdvice
class MissingResource {
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<?> missing(NoResourceFoundException ex) {
        String path = ex.getResourcePath();
        if (path.startsWith("api/") || path.startsWith("assets/") || path.startsWith("images/"))
            return ResponseEntity.notFound().build();
        return ResponseEntity.status(404).contentType(MediaType.TEXT_HTML)
            .body(new ClassPathResource("missing.html"));
    }
}
