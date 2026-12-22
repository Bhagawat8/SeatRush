package app.seatrush.booking;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class CheckoutController {
    private final CheckoutService checkout;
    private final Razorpay gateway;

    CheckoutController(CheckoutService checkout, Razorpay gateway) {
        this.checkout = checkout;
        this.gateway = gateway;
    }

    record Config(String mode, String keyId) {}
    record Start(String coupon) {}
    record Simulation(boolean success) {}

    @GetMapping("/checkout/config")
    Config config() {
        return new Config(gateway.mode(), gateway.publicKey());
    }

    @GetMapping("/checkout")
    List<CheckoutService.Order> history(Principal user) {
        return checkout.history(user.getName());
    }

    @PostMapping("/checkout/{id}/quote")
    CheckoutService.Quote quote(Principal user,@PathVariable UUID id,@RequestBody Start body) {
        return checkout.quote(id,user.getName(),body.coupon()==null?"":body.coupon());
    }

    @PostMapping("/checkout/{id}")
    CheckoutService.Order start(Principal user, @PathVariable UUID id, @RequestBody Start body) {
        return checkout.start(id, user.getName(), body.coupon() == null ? "" : body.coupon().strip());
    }

    @PostMapping("/checkout/{id}/verify")
    CheckoutService.Order verify(Principal user, @PathVariable UUID id, @RequestBody CheckoutService.Callback callback) {
        return checkout.verify(id, user.getName(), callback);
    }

    @PostMapping("/checkout/{id}/simulate")
    CheckoutService.Order simulate(Principal user, @PathVariable UUID id, @RequestBody Simulation body) {
        return checkout.simulate(id, user.getName(), body.success());
    }

    @PostMapping("/checkout/{id}/sync")
    CheckoutService.Order sync(Principal user, @PathVariable UUID id) {
        return checkout.sync(id, user.getName());
    }

    @PostMapping("/checkout/{id}/cancel")
    CheckoutService.Order cancel(Principal user, @PathVariable UUID id) {
        return checkout.cancel(id, user.getName());
    }

    @PostMapping("/checkout/{id}/retry-refund")
    CheckoutService.Order retry(Principal user, @PathVariable UUID id) {
        return checkout.retryRefund(id, user.getName());
    }

    @PostMapping("/payments/webhook")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void webhook(@RequestBody byte[] body, @RequestHeader("X-Razorpay-Signature") String signature) {
        checkout.signal(body, signature);
    }
}
