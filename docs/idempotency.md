# Idempotency design

`POST /charges` must be idempotent: retries or concurrent requests carrying the
same `idempotencyKey` must charge the customer **at most once** and always return
the same charge.

## What this demo does

`ChargeStore.getOrCreate` reserves the idempotency key and creates the charge
atomically using `ConcurrentHashMap.computeIfAbsent`. The create function (which
calls the payment processor) runs at most once per key; concurrent racers for the
same key block and then receive the already-created charge.

This is correct **for a single instance only**. The atomicity comes from an
in-heap map, so if you run two instances behind a load balancer, each has its own
map and two racing requests on different instances will both charge. It is kept
here because it keeps the demo dependency-free and makes the idempotency
behaviour easy to test (see `ChargesRaceConditionTest`).

## What a real, multi-instance deployment needs

### 1. ACID database with a unique constraint (primary mechanism)

Let the database arbitrate the race. Put a `UNIQUE` constraint on
`idempotency_key` and model the charge as a small state machine, because a
payment is *reserve → call processor → finalize* and the process can crash at any
point:

```sql
CREATE TABLE charges (
  idempotency_key TEXT PRIMARY KEY,   -- the unique constraint does the work
  status          TEXT NOT NULL,      -- PENDING | SUCCEEDED | FAILED
  charge_id       TEXT,
  amount          NUMERIC,
  currency        TEXT,
  ...
);
```

Flow:

1. `INSERT (key, status = PENDING)`. Exactly one racer wins; the others get a
   duplicate-key violation and know a charge is already in flight for that key.
2. The winner calls the payment processor, then
   `UPDATE ... SET status = SUCCEEDED, charge_id = ...`.
3. Losers and later retries `SELECT` the row: if `SUCCEEDED`, return the stored
   charge; if still `PENDING`, wait/poll or return `409 Conflict` for the client
   to retry.

The guarantee lives in the database, not in application memory, so it holds for
any number of instances.

### 2. The payment processor's own idempotency key (mandatory backstop)

Stripe and most processors accept an idempotency key on their API and guarantee
they charge the card at most once for a given key — even if *we* call them twice.
Always pass a stable key derived from `idempotencyKey`. This is the last line of
defence for the customer's card if our own logic races or if we retry after
crashing between "processor charged" and "row finalized". For a payments service
this is not optional.

### 3. Distributed lock (optional optimization, never the source of truth)

A distributed lock (e.g. Redis `SET key NX PX <ttl>`, ZooKeeper) can serialize
work across instances before hitting the DB, reducing duplicate-key contention.
But a lock is **not** a correctness guarantee: TTLs can expire mid-charge, clocks
can skew, and the lock service can fail — any of which can admit a second holder.
Use it only on top of the DB unique constraint (#1), never as a replacement.

## Ranking

1. **ACID DB unique constraint + processor idempotency key** — the real solution.
   Correct, durable, survives crashes, needs only the database you already have.
2. **Add a distributed lock** only if measured contention justifies it — an
   optimization layered on #1.
3. **Lock alone** — avoid; false safety without a durable constraint behind it.
