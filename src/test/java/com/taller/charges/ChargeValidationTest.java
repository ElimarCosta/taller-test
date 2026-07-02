package com.taller.charges;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies POST /charges rejects invalid input with 400 instead of charging.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChargeValidationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    private ResponseEntity<String> post(String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return rest.exchange(
                "http://localhost:" + port + "/charges",
                HttpMethod.POST, new HttpEntity<>(json, headers), String.class);
    }

    private String body(String key, String amount, String currency, String email, String token) {
        return "{"
                + "\"idempotencyKey\":\"" + key + "\","
                + "\"amount\":" + amount + ","
                + "\"currency\":\"" + currency + "\","
                + "\"customerEmail\":\"" + email + "\","
                + "\"cardToken\":\"" + token + "\""
                + "}";
    }

    @Test
    void negativeAmountIsRejected() {
        assertEquals(400, post(body("v_neg", "-5.00", "USD", "a@b.com", "tok_visa"))
                .getStatusCode().value());
    }

    @Test
    void zeroAmountIsRejected() {
        assertEquals(400, post(body("v_zero", "0", "USD", "a@b.com", "tok_visa"))
                .getStatusCode().value());
    }

    @Test
    void malformedEmailIsRejected() {
        assertEquals(400, post(body("v_email", "10.00", "USD", "not-an-email", "tok_visa"))
                .getStatusCode().value());
    }

    @Test
    void badCurrencyIsRejected() {
        assertEquals(400, post(body("v_ccy", "10.00", "dollars", "a@b.com", "tok_visa"))
                .getStatusCode().value());
    }

    @Test
    void blankCardTokenIsRejected() {
        assertEquals(400, post(body("v_tok", "10.00", "USD", "a@b.com", ""))
                .getStatusCode().value());
    }

    @Test
    void validRequestStillSucceeds() {
        assertEquals(201, post(body("v_ok", "12.50", "USD", "a@b.com", "tok_visa"))
                .getStatusCode().value());
    }
}
