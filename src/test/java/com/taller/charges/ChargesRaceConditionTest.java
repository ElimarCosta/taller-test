package com.taller.charges;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Proves the duplicate-charge bug: concurrent requests with the SAME
 * idempotency key must all resolve to a single charge, but the
 * check-then-act logic in ChargesService lets every racer through.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChargesRaceConditionTest {

    private static final Pattern ID_PATTERN = Pattern.compile("\"id\":\"(ch_[a-f0-9]+)\"");

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    @Test
    void concurrentRequestsWithSameIdempotencyKeyCreateOnlyOneCharge() throws Exception {
        int concurrency = 8;
        String json = "{"
                + "\"idempotencyKey\":\"race_key\","
                + "\"amount\":12.50,"
                + "\"currency\":\"USD\","
                + "\"customerEmail\":\"racer@example.com\","
                + "\"cardToken\":\"tok_visa\""
                + "}";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> entity = new HttpEntity<>(json, headers);

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        CountDownLatch startGun = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        for (int i = 0; i < concurrency; i++) {
            futures.add(pool.submit(() -> {
                startGun.await();
                ResponseEntity<String> resp = rest.exchange(
                        url("/charges"), HttpMethod.POST, entity, String.class);
                Matcher m = ID_PATTERN.matcher(resp.getBody());
                assertTrue(m.find(), "response should contain a charge id: " + resp.getBody());
                return m.group(1);
            }));
        }

        startGun.countDown();

        Set<String> chargeIds = new HashSet<>();
        for (Future<String> f : futures) {
            chargeIds.add(f.get());
        }
        pool.shutdown();

        assertEquals(1, chargeIds.size(),
                "same idempotency key must always yield the same charge, but the customer was charged "
                        + chargeIds.size() + " times: " + chargeIds);
    }
}
