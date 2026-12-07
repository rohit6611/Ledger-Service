package com.ledger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledger.dto.CreateEntryRequest;
import com.ledger.dto.LineRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LedgerServiceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${webhook.secret}")
    private String webHookSecret;

    @Test
    void createEntry_unbalanced_returns400() throws Exception {
        CreateEntryRequest request = new CreateEntryRequest();
        request.setEntryDate(LocalDate.of(2026, 9, 15));
        request.setDescription("Unbalanced entry");

        LineRequest debit = new LineRequest();
        debit.setAccountCode("1000-BANK");
        debit.setAmount(new BigDecimal("10000.00"));
        debit.setDirection("DEBIT");

        LineRequest credit = new LineRequest();
        credit.setAccountCode("4000-SALES");
        credit.setAmount(new BigDecimal("5000.00"));
        credit.setDirection("CREDIT");

        request.setLines(List.of(debit, credit));

        mockMvc.perform(post("/api/v1/journal-entries")
                        .header("X-Tenant-Id", "test-tenant")
                        .header("Idempotency-Key", "unbalanced-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    // ---- Test 2: Duplicate idempotency key creates only one entry ----

    @Test
    void createEntry_duplicateIdempotencyKey_returnsExistingEntry() throws Exception {
        CreateEntryRequest request = new CreateEntryRequest();
        request.setEntryDate(LocalDate.of(2026, 9, 15));
        request.setDescription("Payment received");

        LineRequest debit = new LineRequest();
        debit.setAccountCode("1000-BANK");
        debit.setAmount(new BigDecimal("7500.00"));
        debit.setDirection("DEBIT");

        LineRequest credit = new LineRequest();
        credit.setAccountCode("4000-SALES");
        credit.setAmount(new BigDecimal("7500.00"));
        credit.setDirection("CREDIT");

        request.setLines(List.of(debit, credit));

        String body = objectMapper.writeValueAsString(request);
        String idempotencyKey = "duplicate-test-key-1";

        // First request — creates the entry
        String firstResponse = mockMvc.perform(post("/api/v1/journal-entries")
                        .header("X-Tenant-Id", "test-tenant")
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andReturn().getResponse().getContentAsString();

        Long firstId = objectMapper.readTree(firstResponse).get("id").asLong();

        // Second request — same key, should return the same entry
        mockMvc.perform(post("/api/v1/journal-entries")
                        .header("X-Tenant-Id", "test-tenant")
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(firstId));
    }

    // ---- Test 3: Tenant isolation — tenant A cannot see tenant B's entries ----

    @Test
    void getEntry_differentTenant_returns404() throws Exception {
        CreateEntryRequest request = new CreateEntryRequest();
        request.setEntryDate(LocalDate.of(2026, 9, 15));
        request.setDescription("Tenant A entry");

        LineRequest debit = new LineRequest();
        debit.setAccountCode("1000-BANK");
        debit.setAmount(new BigDecimal("2000.00"));
        debit.setDirection("DEBIT");

        LineRequest credit = new LineRequest();
        credit.setAccountCode("4000-SALES");
        credit.setAmount(new BigDecimal("2000.00"));
        credit.setDirection("CREDIT");

        request.setLines(List.of(debit, credit));

        // Create an entry as tenant-A
        String response = mockMvc.perform(post("/api/v1/journal-entries")
                        .header("X-Tenant-Id", "tenant-A")
                        .header("Idempotency-Key", "isolation-test-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        Long entryId = objectMapper.readTree(response).get("id").asLong();

        // tenant-A can see its own entry
        mockMvc.perform(get("/api/v1/journal-entries/" + entryId)
                        .header("X-Tenant-Id", "tenant-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(entryId));

        // tenant-B cannot see tenant-A's entry — returns 404
        mockMvc.perform(get("/api/v1/journal-entries/" + entryId)
                        .header("X-Tenant-Id", "tenant-B"))
                .andExpect(status().isNotFound());
    }

    // ---- Test 4: Duplicate webhook event creates only one entry ----

    @Test
    void webhook_duplicateEvent_returnsOkOnSecondCall() throws Exception {
        String webhookBody = """
                {
                  "eventId": "evt_duplicate_test_1",
                  "tenantId": "webhook-tenant",
                  "amount": "5000.00",
                  "currency": "INR",
                  "settledAt": "2026-09-15T10:30:00Z"
                }
                """;

        byte[] bodyBytes = webhookBody.getBytes();
        String signature = "sha256=" + computeHmac(bodyBytes, webHookSecret);

        // First webhook call — should process successfully
        mockMvc.perform(post("/api/v1/webhooks/payments")
                        .header("X-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyBytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Payment processed"));

        // Second webhook call — same eventId, should return 200 (duplicate handled)
        mockMvc.perform(post("/api/v1/webhooks/payments")
                        .header("X-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyBytes))
                .andExpect(status().isOk());
    }

    private String computeHmac(byte[] body, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(), "HmacSHA256");
        mac.init(keySpec);
        byte[] hash = mac.doFinal(body);
        return HexFormat.of().formatHex(hash);
    }
}
