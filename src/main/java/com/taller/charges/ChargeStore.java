package com.taller.charges;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

@Component
public class ChargeStore {

    private final ConcurrentHashMap<String, Charge> byKey = new ConcurrentHashMap<>();
    private final Map<String, Charge> byId  = new ConcurrentHashMap<>();
    private final List<Charge> all = new CopyOnWriteArrayList<>();

    public Charge findByKey(String key) {
        return byKey.get(key);
    }

    /**
     * Atomically returns the charge already stored under {@code key}, or creates one
     * via {@code creator} and stores it. The creator runs at most once per key, even
     * under concurrent calls — this is what makes charge creation idempotent.
     *
     * NOTE: this guarantee is single-instance only. The atomicity comes from an
     * in-heap {@link ConcurrentHashMap}, so two instances behind a load balancer
     * each have their own map and can both charge for the same key. See
     * docs/idempotency.md for how this must be done across instances (ACID DB
     * unique constraint + the payment processor's own idempotency key).
     */
    public Charge getOrCreate(String key, Supplier<Charge> creator) {
        return byKey.computeIfAbsent(key, k -> {
            Charge charge = creator.get();
            byId.put(charge.id(), charge);
            all.add(charge);
            return charge;
        });
    }

    public Charge findById(String id) {
        return byId.get(id);
    }

    public List<Charge> findByEmail(String email) {
        List<Charge> results = new ArrayList<>();
        for (Charge c : all) {
            if (c.customerEmail().equals(email)) {
                results.add(c);
            }
        }
        return results;
    }
}
