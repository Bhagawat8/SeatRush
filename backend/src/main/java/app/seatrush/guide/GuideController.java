package app.seatrush.guide;

import java.security.Principal;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestController
class GuideController {
    private final GuideService guide;
    GuideController(GuideService guide) { this.guide = guide; }

    record Request(@NotBlank @Size(max=80) String city,
                   @NotNull @Size(max=8) List<@NotBlank @Size(max=240) String> turns) {
        @Override public String toString() { return "Guide request [private]"; }
    }

    @PostMapping("/api/guide")
    GuideService.Answer ask(@Valid @RequestBody Request request, Principal user) {
        return guide.ask(request.city().strip(), request.turns(), user == null ? null : user.getName());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void invalid() {}
}
