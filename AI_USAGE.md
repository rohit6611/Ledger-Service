# AI Usage Documentation

## AI Tool Used

**Claude (Anthropic)** — conversational AI assistant, used for specific implementation help.

## How AI Was Used

AI was used for two specific parts of the implementation:

### 1. Hibernate `@Filter` for Tenant Isolation

I knew I needed automatic tenant filtering on database queries, but I hadn't used Hibernate's `@FilterDef` / `@Filter` annotations before. I used Claude to understand how to:
- Define the filter on the `JournalEntry` entity with `@FilterDef` and `@Filter`
- Enable it per-request using `entityManager.unwrap(Session.class).enableFilter(...)`
- Wire it up via a Spring MVC `HandlerInterceptor` registered in `WebMvcConfig`

### 2. HMAC-SHA256 Signature Computation for Webhooks

I used Claude to get the correct Java code for computing the HMAC hash and comparing it securely:
- Using `javax.crypto.Mac` with `HmacSHA256` algorithm
- Converting the result to hex using `HexFormat`
- Using `MessageDigest.isEqual()` for constant-time comparison instead of `String.equals()`

### 3. Docker Setup

I used Claude to generate the `Dockerfile` (multi-stage build with eclipse-temurin:17) and `docker-compose.yml` (PostgreSQL 15 + app service).

### 4. Code Polishing

Claude helped clean up and polish code in a few places — improving naming, formatting, and making error messages more descriptive.
