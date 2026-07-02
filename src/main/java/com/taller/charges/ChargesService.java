package com.taller.charges;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

@Service
public class ChargesService {

    private static final Logger log = Logger.getLogger(ChargesService.class.getName());

    // Stripe API key, injected from configuration (env var / .env), never hardcoded.
    private final String stripeApiKey;

    private final ChargeStore store;
    private final PaymentProcessor processor;
    private final AuditLog audit;

    public ChargesService(ChargeStore store, PaymentProcessor processor, AuditLog audit,
                          @Value("${stripe.api-key:}") String stripeApiKey) {
        this.store = store;
        this.processor = processor;
        this.audit = audit;
        this.stripeApiKey = stripeApiKey;
    }

    public ChargeResult createCharge(ChargeRequest req) {
        // Reserve the idempotency key and process the charge atomically: the
        // processor is hit at most once per key, even under concurrent requests.
        AtomicBoolean created = new AtomicBoolean(false);
        Charge charge = store.getOrCreate(req.idempotencyKey(), () -> {
            created.set(true);
            return processor.charge(req);
        });

        // Audit only the request that actually created the charge, so retries
        // with the same key don't produce duplicate audit entries. A failure to
        // audit must never fail an already-succeeded charge.
        if (created.get()) {
            try {
                audit.logCharge(charge, req.customerEmail(), req.cardToken());
            } catch (RuntimeException e) {
                log.warning("failed to audit charge " + charge.id() + ": " + e.getMessage());
            }
        }

        return new ChargeResult(charge, created.get());
    }
}

@Service
class PaymentProcessor {
    public Charge charge(ChargeRequest req) {
        // Simulate latency talking to the processor
        try { Thread.sleep(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        String id = "ch_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return new Charge(id, req.amount(), req.currency(), req.customerEmail(), "succeeded", Instant.now().toString());
    }
}

@Service
class AuditLog {
    private static final Logger log = Logger.getLogger(AuditLog.class.getName());

    public void logCharge(Charge charge, String customerEmail, String cardToken) {
        log.info(String.format(
                "audit charge=%s amount=%s %s email=%s card=%s at=%s",
                charge.id(), charge.amount(), charge.currency(),
                maskEmail(customerEmail), maskToken(cardToken), charge.createdAt()
        ));
    }

    /**
     * Masks an email for logging: keeps the first character of the local part
     * and the full domain for tracing, redacting the rest of the local part.
     * e.g. "happy@example.com" -> "h***@example.com".
     */
    static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "(none)";
        }
        int at = email.indexOf('@');
        if (at < 1) {
            return "****";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    /**
     * Masks a card token for logging: keeps only the last 4 characters for
     * tracing and redacts the rest. Tokens are variable length, so we never
     * reveal more than the tail, and the fixed "****" prefix avoids leaking the
     * token's actual length.
     */
    static String maskToken(String cardToken) {
        if (cardToken == null || cardToken.isBlank()) {
            return "(none)";
        }
        int visible = 4;
        if (cardToken.length() <= visible) {
            return "****";
        }
        return "****" + cardToken.substring(cardToken.length() - visible);
    }
}
