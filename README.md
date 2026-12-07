# Multi-Tenant Accounting Ledger Service

A Spring Boot backend service that provides double-entry accounting (journal entries) for multiple tenants (businesses), with strict data isolation, idempotency guarantees, and payment webhook processing.

---

## How to Run

### Prerequisites
- Java 17+
- Maven 3.x
- PostgreSQL 15 (or use Docker)

### Option 1: Docker Compose (Recommended)
```bash
docker compose up
```
This starts PostgreSQL and the application together. The API will be available at `http://localhost:8081`.

### Option 2: Manual Setup
1. Start PostgreSQL and create a database called `ledger`
2. Update `src/main/resources/application.yml` with your DB credentials
3. Run:
```bash
mvn clean package -DskipTests
java -jar target/ledger-service-1.0.0.jar
```
The API will be available at http://localhost:8080

### How to Run Tests
```bash
mvn test
```
Tests use H2 in-memory database — no PostgreSQL needed.

---

## Tech Stack

| Concern          | Choice                              | Why                                                            |
|------------------|-------------------------------------|----------------------------------------------------------------|
| Language         | Java 17                             | requirement                                         |
| Framework        | Spring Boot 3.2.5                   | requirement                                         |
| Database Access  | Spring Data JPA + Hibernate         | requirement                                         |
| Database         | PostgreSQL (H2 for tests)           |  requirement                                         |
| Schema Migration | Flyway                              | 
                              |                                      |

---

## API Endpoints

You can also refer postman collection present in the project structure.

### Part 1 — Ledger API

#### 1. Create a Journal Entry

```
POST /api/v1/journal-entries
```

**Headers:**
```
X-Tenant-Id: acme-corp
Idempotency-Key: 7f3a9c21-4e88-4b3a-9f01-2c5d8e4a1b77
```

**Request Body:**
```json
{
  "entryDate": "2026-09-15",
  "description": "Customer payment received",
  "lines": [
    { "accountCode": "1000-BANK",  "amount": "10000.00", "direction": "DEBIT" },
    { "accountCode": "4000-SALES", "amount": "10000.00", "direction": "CREDIT" }
  ]
}
```

**Success Response (201 Created):**
```json
{
  "id": 1,
  "tenantId": "acme-corp",
  "entryDate": "2026-09-15",
  "description": "Customer payment received",
  "originalEntryId": null,
  "reversed": false,
  "createdAt": "2026-09-15T10:30:00Z",
  "lines": [
    { "id": 1, "accountCode": "1000-BANK",  "amount": 10000.00, "direction": "DEBIT" },
    { "id": 2, "accountCode": "4000-SALES", "amount": 10000.00, "direction": "CREDIT" }
  ]
}
```

**Error — Unbalanced Entry (400):**
```json
{
  "error": "Entry is not balanced. Total debits (10000.00) do not equal total credits (5000.00)"
}
```

#### 2. List Journal Entries

```
GET /api/v1/journal-entries?from=2026-09-01&to=2026-09-30&page=0&size=20
```

**Headers:** `X-Tenant-Id: acme-corp`

Returns paginated entries for that tenant, optionally filtered by date range. Both `from` and `to` are optional.

#### 3. Get a Single Entry

```
GET /api/v1/journal-entries/{id}
```

**Headers:** `X-Tenant-Id: acme-corp`

Returns the entry if it belongs to the requesting tenant. Returns 404 if the entry does not exist or belongs to a different tenant (no information leakage).

#### 4. Reverse an Entry

```
POST /api/v1/journal-entries/{id}/reverse
```

**Headers:** `X-Tenant-Id: acme-corp`

Creates a new entry with debits and credits swapped, cancelling the original. The original entry is never modified except for marking `is_reversed = true`. Both entries remain readable.

**Error — Already Reversed (409):**
```json
{
  "error": "Entry has already been reversed"
}
```

#### 5. Get Account Balance

```
GET /api/v1/accounts/{accountCode}/balance?asOf=2026-09-30
```

**Headers:** `X-Tenant-Id: acme-corp`

Returns the balance (total debits minus total credits) for the given account, across all of that tenant's entries. The `asOf` parameter is optional — omit it to get the balance across all entries.

**Response:**
```json
{
  "accountCode": "1000-BANK",
  "balance": 10000.00,
  "asOfDate": "2026-09-30",
  "tenantId": "acme-corp"
}
```

---

### Part 2 — Payment Webhook

#### 6. Receive Payment Notification

```
POST /api/v1/webhooks/payments
```

**Headers:**
```
X-Signature: sha256=<hex HMAC of the raw request body>
```

**Request Body:**
```json
{
  "eventId": "evt_9f2b7c41",
  "tenantId": "acme-corp",
  "amount": "2500.00",
  "currency": "INR",
  "settledAt": "2026-09-15T10:32:00Z"
}
```

**Success Response (200 OK):**
```json
{
  "message": "Payment processed"
}
```

**Error — Invalid Signature (401):**
```json
{
  "error": "Invalid webhook signature"
}
```

**What this endpoint does:**
1. Verifies the HMAC-SHA256 signature against the **raw request body bytes**
2. Checks for duplicate `eventId` (idempotent — same event twice creates one entry)
3. Creates a journal entry: debit `1000-BANK`, credit `4000-REVENUE`
4. Returns 200 only after the database commit succeeds
5. If journal entry creation fails, marks the event as FAILED for retry

---

## Key Design Decisions

### 1. How Duplicate Entries Are Prevented (Idempotency)

**Problem:** A client sends a POST request, the network times out, and the client retries. If we create a second entry, the books are wrong.

**Solution:** The client sends an `Idempotency-Key` header with every POST. We store this key alongside the entry in the database with a **UNIQUE constraint on `(tenant_id, idempotency_key)`**.

**Why a UNIQUE constraint and not "check then insert"?**

A simple "SELECT to check if exists, then INSERT" approach has a race condition:

```
Thread 1: SELECT ... WHERE idempotency_key = 'abc' → not found
Thread 2: SELECT ... WHERE idempotency_key = 'abc' → not found
Thread 1: INSERT ... idempotency_key = 'abc' → success (entry #1 created)
Thread 2: INSERT ... idempotency_key = 'abc' → success (entry #2 created!) ← WRONG
```

With a UNIQUE constraint, the database handles the race:

```
Thread 1: INSERT ... idempotency_key = 'abc' → success
Thread 2: INSERT ... idempotency_key = 'abc' → DataIntegrityViolationException
         → We catch this, find the existing entry, and return it
```

The database enforces uniqueness atomically regardless of how many threads or service instances are running. This is the safest approach.

### 2. How Tenants Are Kept Separate

**Approach: Two layers of protection (defense in depth)**

**Layer 1 — Hibernate `@Filter` (safety net for new developers):**

The `JournalEntry` entity has a Hibernate `@FilterDef` and `@Filter` annotation:
```java
@FilterDef(name = "tenantFilter", parameters = @ParamDef(name = "tenantId", type = String.class))
@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")
```

A `TenantInterceptor` enables this filter at the start of every request using the tenant ID from `TenantContext`. This means **every JPQL/HQL query** that touches `JournalEntry` automatically gets `AND tenant_id = :tenantId` appended by Hibernate — even if the developer writes just `findAll()`.

This satisfies the requirement: *"Make it so that a developer who forgets about tenants still writes safe code."*

**Layer 2 — Explicit `tenantId` in all repository queries (belt):**

Every repository method still includes `tenantId` as a parameter — e.g., `findByIdAndTenantId(id, tenantId)`. Even if someone disables the Hibernate filter, queries still filter by tenant.

**How the tenant flows through the system:**
1. `TenantFilter` (servlet filter) reads `X-Tenant-Id` header → stores in `TenantContext` (ThreadLocal)
2. `TenantInterceptor` (Spring MVC interceptor) reads from `TenantContext` → enables Hibernate filter on the Session
3. Service layer reads `TenantContext.getTenantId()` → passes to repository methods
4. All queries are filtered by tenant at two levels (Hibernate filter + explicit parameter)
5. `TenantFilter` finally block clears the `ThreadLocal` after each request

**What this prevents:** If tenant `acme-corp` tries to fetch an entry that belongs to tenant `globex`, the query returns nothing — not even confirmation that the entry exists. The response is a plain 404.

**How someone could still defeat it:**
- Writing native SQL queries that bypass Hibernate entirely
- Manually disabling the filter with `session.disableFilter("tenantFilter")` AND removing `tenantId` from the query
- Removing the `TenantInterceptor` from `WebMvcConfig`

### 3. Why Validation Lives in the Service Layer

The balance check (`total debits == total credits`) is in `JournalEntryServiceImpl.validateBalance()`, not the controller or the database.

**Why not the controller?**
- The controller should only handle HTTP concerns (parsing request, returning status codes)
- The webhook also creates journal entries through the same service — validation runs once, in one place
- If it was in the controller, every new entry point would need its own copy

**Why not the database?**
- A SQL CHECK constraint that sums across child rows in a different table is complex and database-specific
- The error messages would be unclear (generic SQL constraint violation instead of a specific message)
- The service layer can give a clear, specific error before the data ever reaches the database

**Why the service layer is right:**
- It's testable without spinning up a web server (unit tests can call the service directly)
- It's reusable by any entry point (controller, webhook, scheduled retry job)
- It keeps business rules centralized in one place

### 4. What Type Is Used for Money

**Java:** `BigDecimal`
**Database:** `DECIMAL(19, 2)`

**Why not `double` or `float`?**
```
double x = 0.1 + 0.2;  // = 0.30000000000000004, not 0.3
```

Floating-point types cannot represent decimal fractions exactly. In accounting, even a 1 paisa difference means the books don't balance. `BigDecimal` stores exact decimal values with no rounding errors.

`DECIMAL(19, 2)` in the database means up to 19 digits total with 2 decimal places — enough for any realistic currency amount.

We use `BigDecimal.compareTo()` instead of `.equals()` for balance checking, because `BigDecimal("10.0").equals(BigDecimal("10.00"))` is `false` (different scale), but `.compareTo()` correctly returns `0` (equal value).

### 5. Reversal Policy: Allow Only Once

If someone tries to reverse an already-reversed entry, we return `409 Conflict`.

**Why?** Reversing a reversal would recreate the original entry's effect, which is confusing and error-prone. If the user genuinely needs to redo the original transaction, they should create a fresh entry. This keeps the audit trail clear.


### 6. How the Webhook Is Handled

**Situation 1 — Authenticity:** The payment provider sends an HMAC-SHA256 signature in the `X-Signature` header. We verify it against the **raw request body bytes**, not the parsed JSON object. This matters because parsing and re-serializing JSON can change whitespace or field ordering, producing a different hash. We use a `CachedBodyRequestWrapper` to capture the raw bytes before Spring parses the body, then verify the HMAC on those exact bytes.

**Situation 2 — Duplicate notifications:** The `eventId` from the payment provider is stored in a `webhook_events` table with a UNIQUE constraint. Same pattern as the idempotency key — the database rejects duplicates atomically, even under concurrent requests.

**Situation 3 — Response code:** We return 200 **only after** the database commit succeeds. If the write fails, we return 500, which tells the payment provider to retry later. If the event is a duplicate (already processed), we return 200 so the provider stops retrying.

**Situation 4 — Failure recovery:** If creating the journal entry fails (e.g., transient DB error), we save the webhook event with `status = FAILED`. A `@Scheduled` retry job runs every 60 seconds, finds all FAILED events, and reattempts creating the journal entry. If the database is completely down and even the webhook event can't be saved, we return 500 and rely on the payment provider's built-in retry mechanism as the primary recovery path for total outages.

**Two safety nets:**
- **Provider retries** → handles total database outage (we return 500, provider retries later)
- **webhook_events + retry job** → handles partial failures (event saved, journal entry failed)

---

## Database Schema

Three tables managed by Flyway migration (`V1__create_tables.sql`):

### journal_entries
| Column            | Type         | Purpose                                              |
|-------------------|--------------|------------------------------------------------------|
| id                | BIGINT (PK)  | Auto-increment primary key                           |
| tenant_id         | VARCHAR(100) | Which business owns this entry                       |
| idempotency_key   | VARCHAR(255) | Client-provided key to prevent duplicates            |
| entry_date        | DATE         | When the transaction happened                        |
| description       | VARCHAR(500) | Human-readable note                                  |
| original_entry_id | BIGINT (FK)  | If this is a reversal, points to the original entry  |
| is_reversed       | BOOLEAN      | Whether this entry has been reversed                 |
| created_at        | TIMESTAMP    | When we saved it                                     |

**Key constraint:** `UNIQUE(tenant_id, idempotency_key)` — prevents duplicate entries even under concurrent requests.

### journal_entry_lines
| Column       | Type           | Purpose                             |
|--------------|----------------|-------------------------------------|
| id           | BIGINT (PK)    | Auto-increment primary key          |
| entry_id     | BIGINT (FK)    | Which journal entry this belongs to |
| account_code | VARCHAR(100)   | Account identifier (plain string)   |
| amount       | DECIMAL(19, 2) | Money amount (always positive)      |
| direction    | VARCHAR(10)    | "DEBIT" or "CREDIT"                 |

**Constraints:** `CHECK(direction IN ('DEBIT', 'CREDIT'))`, `CHECK(amount > 0)`

### webhook_events
| Column     | Type         | Purpose                                          |
|------------|--------------|--------------------------------------------------|
| id         | BIGINT (PK)  | Auto-increment primary key                       |
| event_id   | VARCHAR(255) | Payment provider's event ID                      |
| tenant_id  | VARCHAR(100) | Which tenant this payment is for                 |
| payload    | TEXT         | Raw JSON body (for retry/debugging)              |
| status     | VARCHAR(20)  | PENDING, PROCESSED, or FAILED                    |
| created_at | TIMESTAMP    | When we received it                              |

**Key constraint:** `UNIQUE(event_id)` — prevents processing the same payment notification twice.

---

## Project Structure

```
ledger-service/
├── docker-compose.yml
├── Dockerfile
├── pom.xml
├── README.md
│
├── src/main/java/com/ledger/
│   ├── LedgerApplication.java                  ← Entry point, @EnableScheduling
│   │
│   ├── config/
│   │   ├── TenantContext.java                  ← ThreadLocal tenant holder
│   │   ├── TenantFilter.java                  ← Reads X-Tenant-Id from header
│   │   ├── TenantInterceptor.java             ← Enables Hibernate @Filter per request
│   │   ├── WebMvcConfig.java                  ← Registers the interceptor
│   │   ├── WebhookRawBodyFilter.java          ← Caches raw bytes for HMAC verification
│   │   └── CachedBodyRequestWrapper.java      ← Wraps request to allow re-reading body
│   │
│   ├── entity/
│   │   ├── JournalEntry.java                  ← journal_entries + Hibernate @Filter
│   │   ├── JournalEntryLine.java              ← journal_entry_lines
│   │   └── WebhookEvent.java                  ← webhook_events
│   │
│   ├── dto/
│   │   ├── CreateEntryRequest.java            ← POST body for journal entries
│   │   ├── LineRequest.java                   ← Each line in the entry
│   │   ├── EntryResponse.java                 ← Journal entry API response
│   │   ├── LineResponse.java                  ← Each line in the response
│   │   ├── BalanceResponse.java               ← Account balance API response
│   │   └── WebhookRequest.java                ← Payment notification body
│   │
│   ├── repository/
│   │   ├── JournalEntryRepository.java        ← Entries + balance queries
│   │   └── WebhookEventRepository.java        ← Webhook event tracking
│   │
│   ├── service/
│   │   ├── JournalEntryService.java           ← Interface
│   │   ├── WebhookService.java                ← Interface
│   │   ├── WebhookRetryJob.java               ← @Scheduled retry for failed webhooks
│   │   └── impl/
│   │       ├── JournalEntryServiceImpl.java   ← Ledger business logic
│   │       └── WebhookServiceImpl.java        ← HMAC verification + payment processing
│   │
│   ├── controller/
│   │   ├── JournalEntryController.java        ← 4 journal entry endpoints
│   │   ├── AccountController.java             ← Balance endpoint
│   │   └── WebhookController.java             ← Payment webhook endpoint
│   │
│   └── exception/
│       ├── UnbalancedEntryException.java       ← 400
│       ├── EntryNotFoundException.java         ← 404
│       ├── AlreadyReversedException.java       ← 409
│       ├── InvalidSignatureException.java      ← 401
│       ├── DuplicateEventException.java        ← 200 (already processed)
│       └── GlobalExceptionHandler.java         ← Maps exceptions → HTTP responses
│
├── src/main/resources/
│   ├── application.yml                         ← PostgreSQL + webhook secret config
│   └── db/migration/
│       └── V1__create_tables.sql               ← Flyway migration (3 tables)
│
└── src/test/resources/
    └── application-test.yml                    ← H2 config for tests
```

---

## Request Flows

### Create Journal Entry
```
POST /api/v1/journal-entries
  Headers: X-Tenant-Id: acme-corp, Idempotency-Key: key-123

  1. TenantFilter → reads header → TenantContext.setTenantId("acme-corp")
  2. TenantInterceptor → enables Hibernate @Filter with "acme-corp"
  3. Spring validates @NotNull, @NotBlank, @Pattern on request body
  4. Controller → service.createEntry(request, "key-123")
  5. Service validates: sum(debits) == sum(credits)
  6. Service saves: repository.save(entry)
     - NEW key → INSERT succeeds → return 201
     - DUPLICATE key → catch exception → find existing → return it
  7. TenantFilter finally → TenantContext.clear()
```

### Payment Webhook
```
POST /api/v1/webhooks/payments
  Header: X-Signature: sha256=a1b2c3d4...

  1. WebhookRawBodyFilter → caches raw bytes in CachedBodyRequestWrapper
  2. Controller → gets raw bytes from wrapper
  3. webhookService.verifySignature(rawBytes, header)
     - Computes HMAC-SHA256 on raw bytes using shared secret
     - Compares with header using constant-time comparison
     - Mismatch → 401 Unauthorized
  4. Controller → parses JSON from raw bytes (now trusted)
  5. webhookService.processPayment(request, rawPayload)
     a. Saves webhook_event (eventId UNIQUE → rejects duplicates)
     b. Sets TenantContext from request body
     c. Creates journal entry (debit BANK, credit REVENUE)
     d. Success → status=PROCESSED → return 200
     e. Failure → status=FAILED → return 500 (provider retries)
  6. WebhookRetryJob (@Scheduled every 60s)
     - Finds FAILED events → reattempts journal entry creation
```

---

## Assumptions

1. Account codes are plain strings — no account table or chart of accounts is maintained
2. One currency per tenant — no currency conversion
3. `Idempotency-Key` header is required for POST journal entry requests (client must provide it)
4. Reversals are allowed only once per entry — reversing a reversed entry returns 409
5. The `asOf` date for balance queries is inclusive
6. Entries are sorted by `entry_date` descending in list responses
7. Webhook uses fixed account codes: `1000-BANK` (debit) and `4000-REVENUE` (credit)
8. The webhook shared secret is stored in `application.yml` — in production this would come from a secrets manager

---

## What Would Be Done Next With More Time

1. **Transactional Outbox Pattern** — For publishing events to Kafka when a journal entry is created. Write the event to an `outbox` table in the same database transaction as the journal entry, then a separate poller publishes it to Kafka. This prevents the scenario where a Kafka message is published but the database transaction rolls back.

2. **Idempotency key expiry** — In production, idempotency keys should expire after a period (e.g., 24 hours) to prevent the table from growing indefinitely. A scheduled job would clean up old keys.

3. **Pagination metadata in responses** — Include total count, total pages, and next/previous page links in paginated responses.

4. **Request logging and audit trail** — Log every API call with tenant ID, endpoint, and timestamp for debugging and compliance.

5. **Database connection pooling tuning** — Configure HikariCP pool size based on expected concurrent requests per tenant.

6. **Webhook retry backoff** — Currently retries every 60 seconds. In production, use exponential backoff with a max retry count before moving to a dead-letter queue.

7. **Health check endpoint** — Add Spring Actuator health endpoint to monitor database connectivity and webhook retry queue depth.

---

## What Was Deliberately Left Out

- **UI / frontend** — not requested
- **Authentication / login** — tenant header is sufficient per assignment
- **Account management** — account codes are plain strings, no chart of accounts
- **Currency conversion** — one currency per tenant assumed
- **CI/CD pipelines** — not requested
- **Caching / rate limiting** — explicitly excluded by assignment
