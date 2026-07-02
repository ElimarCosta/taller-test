package com.taller.charges;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A fresh idempotency key creates the charge (201); replaying the same key
 * returns the existing charge (200), not a second "Created".
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IdempotentReplayStatusTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    private ResponseEntity<String> post() {
        String json = "{"
                + "\"idempotencyKey\":\"replay_key\","
                + "\"amount\":12.50,"
                + "\"currency\":\"USD\","
                + "\"customerEmail\":\"replay@example.com\","
                + "\"cardToken\":\"tok_visa\""
                + "}";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return rest.exchange(
                "http://localhost:" + port + "/charges",
                HttpMethod.POST, new HttpEntity<>(json, headers), String.class);
    }

    private String idOf(String body) {
        int i = body.indexOf("\"id\":\"") + 6;
        return body.substring(i, body.indexOf('"', i));
    }

    @Test
    void freshKeyReturns201AndReplayReturns200WithSameCharge() {
        ResponseEntity<String> first = post();
        assertEquals(201, first.getStatusCode().value(), "fresh key should be 201 Created");

        ResponseEntity<String> replay = post();
        assertEquals(200, replay.getStatusCode().value(), "replayed key should be 200 OK");

        assertEquals(idOf(first.getBody()), idOf(replay.getBody()),
                "replay must return the same charge, not a new one");
    }
}
