# Working session log

This document records the prompts that drove the hardening of the charges
service and the change made in response to each, in order. It's a human-readable
trail of *why* the code looks the way it does, complementary to the git history.

Severity labels (C = Critical, H = High, M = Medium, L = Low) refer to the audit
in step 4.

---

### 1. "Lets work in this Taller folder"

Explored the folder. It contained the `java-charges` Spring Boot project (plus an
`.idea/` dir and the original `.zip`).

### 2. "i have this project, it's a charge project — lets find the documentation to get context"

Read `README.md`, `pom.xml`, and all sources. Summarized the project: a small
payments API (`POST /charges` idempotent, `GET /charges/{id}`,
`GET /customers/search?email=`) backed by in-memory storage. The README states
two known issues: duplicate charges and a security flag.

### 3. "before doing any fix, lets create a race condition failing test to have some proof"

Added `ChargesRaceConditionTest` — fires 8 concurrent `POST /charges` with the
same idempotency key and asserts a single charge results. Added `spring-tx` to
the pom so the pre-existing `@Transactional` code would compile. **Result: test
failed — 8 concurrent requests produced 8 distinct charges.** Proof captured.

### 4. "list any problems in the flow (race conditions, spring annotations, sql injections, and more) and classify by severity"

Produced a severity-classified audit:

- **Critical:** C1 duplicate charges (idempotency race), C2 SQL injection in
  `findByEmail`, C3 hardcoded live Stripe key in source.
- **High:** H1 no auth/authz on endpoints, H2 card token + email in logs,
  H3 non-thread-safe store.
- **Medium:** M1 dead `@Transactional` (self-invoked), M2 no input validation,
  M3 "fire and forget" audit actually synchronous, M4 charge persisted before
  audit with no compensation.
- **Low:** L1 `double` for money, L2 field injection, L3 NPE on empty body,
  L4 no global exception handler.

### 5. "run the test again with our failing test"

Re-ran the race test — still failed, 8 charges again. Confirmed the race
reproduces reliably.

### 6. "start fixing from highest severity, one by one — start with the duplicate charges" (C1)

Made check-and-create atomic per idempotency key using
`ConcurrentHashMap.computeIfAbsent` in `ChargeStore.getOrCreate`; the payment
processor is now invoked at most once per key. Audit fires only for the request
that created the charge. Removed the dead `@Transactional persist()` (resolving
**M1**) and reverted the temporary `spring-tx` dependency. Backing collections
switched to `ConcurrentHashMap`/`CopyOnWriteArrayList` (resolving **H3**).
**Result: race test passes — 1 charge; all tests green.**

### 7. "no new dependencies. In a real, multi-instance world, what are the options — distributed lock and/or ACID DB?"

Discussion (no code): the in-memory fix is single-instance only. The real
solution is an ACID DB unique constraint on the idempotency key (with a
PENDING → SUCCEEDED state machine), plus the payment processor's own idempotency
key as a mandatory backstop. A distributed lock is an optional optimization, not
a source of truth.

### 8. "we could add some documentation about this subject"

Created `docs/idempotency.md` with the full design writeup. Added a `NOTE` on
`getOrCreate` flagging the single-instance limitation, and a "Design notes" link
in the README.

### 9. "our main problem is solved, tested and documented — move to the next" (C2)

Began the SQL-injection fix in `findByEmail`.

### 10. "just remove the SQL of this demo; clarify why in the commit message" (C2)

Removed the concatenated SQL string and its logging entirely — the in-memory demo
has no database, so the query was a non-functional stub and the only injection
surface. `findByEmail` is now a plain in-process filter. Removed the now-unused
logger. Injection vector eliminated at the source.

### 11. "remove the hardcoded key, move it into a .env file, and create a .gitignore" (C3)

Removed the hardcoded `sk_live_...` constant; the key is now injected via
`@Value("${stripe.api-key:}")`. Added `src/main/resources/application.properties`
that loads a `.env` file through Spring's built-in `spring.config.import`
(no new dependency). Created `.env` (gitignored, holds the value), `.env.example`
(placeholder template), and `.gitignore`. Verified the key resolves from `.env`
with a throwaway test, then removed it. Added a README Configuration section.
**Note: the key was previously in source and must be rotated in Stripe.**

### 12. "what is the next problem to discuss?"

Summarized remaining items; recommended H1 (auth). Noted H3 was already closed by
the C1 work.

### 13. "for H2, how many characters does the token have, to log only a small part for tracing?"

The token here is `tok_visa` (8 chars) but is an unconstrained, variable-length
string in general. Implemented `maskToken` in `AuditLog`: keeps the last 4
characters, fixed `****` prefix (`tok_visa` → `****visa`). Verified in log output.

### 14. "also mask the email to keep it traceable" (H2)

Implemented `maskEmail`: keeps the first character of the local part and the full
domain (`happy@example.com` → `h***@example.com`). **H2 resolved.**

### 15. "lets move to the next problem" (H1)

Presented H1 and asked whether to use Spring Security or a lightweight,
dependency-free API-key filter. (No preference given.)

### 16. "we are skipping H1, lets move to the mediums" (M2)

Added Bean Validation constraints to `ChargeRequest` (`@NotBlank`, `@Positive`,
`@Pattern` for currency, `@Email`) and `@Valid` on the controller, so invalid
input returns 400 instead of charging. Removed the manual idempotency-key check
(now covered by `@NotBlank`). Added `ChargeValidationTest` (6 cases). This also
resolved **L3** (clean 400 on empty body). Used the validation starter already on
the classpath — no new dependency.

### 17. "skip M3 since it's just about the comment" (M4)

Skipped M3. For M4, wrapped the audit call in `try/catch` so a logging failure can
never fail an already-succeeded charge (also captures M3's intent).

### 18. "yes, M4 is already solved for this demo" → into the Lows (L1)

Switched money from `double` to `BigDecimal` in `Charge` and `ChargeRequest`, with
`@NotNull` + `@Positive` + `@Digits(integer=12, fraction=2)`.

### 19. "fix L1 to use BigDecimal since we're working with money"

Confirmed L1 was already implemented in the previous step; no further change.

### 20. "as the last one, handle L2 — constructor injection instead of field" (L2)

Converted `ChargesController` and `ChargesService` from field `@Autowired` to
constructor injection; dependencies are now `final`.

### 21. "looks like you missed the return being always 201"

Fixed: `POST /charges` returned 201 even on idempotent replay. Added
`ChargeResult(charge, created)`; the controller now returns **201** on create and
**200** on replay. Added `IdempotentReplayStatusTest`.

### 22. "push the repo to the remote https://github.com/ElimarCosta/taller-test"

Initialized git at the `java-charges` project root, verified `.env` was ignored
and not staged, committed, and pushed `main`. `.env.example` is included; the real
`.env`, `target/`, and the parent `.idea/`/`.zip` are not.

### 23. "include the prompts and the changes done in the project"

Created this document.

---

## Final status

| Sev | Item | Status |
|-----|------|--------|
| Critical | C1 duplicate charges (race) | Fixed + regression test |
| Critical | C2 SQL injection | Removed |
| Critical | C3 hardcoded live key | Externalized to `.env` |
| High | H1 no auth/authz | Skipped (deferred) |
| High | H2 card/PII in logs | Masked |
| High | H3 non-thread-safe store | Fixed (via C1) |
| Medium | M1 dead `@Transactional` | Removed (via C1) |
| Medium | M2 no input validation | Added + tests |
| Medium | M3 fake-async audit comment | Skipped |
| Medium | M4 audit failure breaks charge | Hardened |
| Low | L1 `double` money | `BigDecimal` |
| Low | L2 field injection | Constructor injection |
| Low | L3 NPE on empty body | Fixed (via M2) |
| Low | L4 no global error handler | Not started |

All implemented changes are covered by tests (10 total, all green). No runtime
dependencies were added.
