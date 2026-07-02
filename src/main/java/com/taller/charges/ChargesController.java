package com.taller.charges;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class ChargesController {

    private final ChargesService service;
    private final ChargeStore store;

    public ChargesController(ChargesService service, ChargeStore store) {
        this.service = service;
        this.store = store;
    }

    @PostMapping("/charges")
    public ResponseEntity<Charge> createCharge(@Valid @RequestBody ChargeRequest req) {
        // 201 when this request created the charge; 200 when a replay of the same
        // idempotency key returned the existing one.
        ChargeResult result = service.createCharge(req);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.charge());
    }

    @GetMapping("/charges/{id}")
    public ResponseEntity<Charge> getCharge(@PathVariable String id) {
        Charge c = store.findById(id);
        return c == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(c);
    }

    @GetMapping("/customers/search")
    public List<Charge> searchCustomers(@RequestParam String email) {
        // Quick lookup by email for the support team
        return store.findByEmail(email);
    }
}
