package com.ledger.service.impl;

import com.ledger.config.TenantContext;
import com.ledger.dto.CreateEntryRequest;
import com.ledger.dto.LineRequest;
import com.ledger.dto.WebhookRequest;
import com.ledger.entity.WebhookEvent;
import com.ledger.exception.DuplicateEventException;
import com.ledger.exception.InvalidSignatureException;
import com.ledger.repository.WebhookEventRepository;
import com.ledger.service.JournalEntryService;
import com.ledger.service.WebhookService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;

@Service
public class WebhookServiceImpl implements WebhookService {

    private final WebhookEventRepository webhookEventRepository;
    private final JournalEntryService journalEntryService;

    @Value("${webhook.secret}")
    private String webhookSecret;

    private static final String BANK_ACCOUNT = "1000-BANK";
    private static final String REVENUE_ACCOUNT = "4000-REVENUE";

    public WebhookServiceImpl(WebhookEventRepository webhookEventRepository,
                               JournalEntryService journalEntryService) {
        this.webhookEventRepository = webhookEventRepository;
        this.journalEntryService = journalEntryService;
    }

    @Override
    @Transactional
    public void processPayment(WebhookRequest request, String rawPayload) {

        // Step 1: Save the webhook event (safety net for failures)
        WebhookEvent event = new WebhookEvent();
        event.setEventId(request.getEventId());
        event.setTenantId(request.getTenantId());
        event.setPayload(rawPayload);
        event.setStatus("PENDING");

        try {
            webhookEventRepository.save(event);
        } catch (DataIntegrityViolationException ex) {
            // Duplicate eventId — already processed or in progress
            throw new DuplicateEventException("Event already processed: " + request.getEventId());
        }

        // Step 2: Set tenant context and create the journal entry
        try {
            TenantContext.setTenantId(request.getTenantId());

            // Build a journal entry: Debit Bank, Credit Revenue
            CreateEntryRequest entryRequest = new CreateEntryRequest();
            entryRequest.setEntryDate(LocalDate.parse(request.getSettledAt().substring(0, 10)));
            entryRequest.setDescription("Payment received: " + request.getEventId());

            LineRequest debitLine = new LineRequest();
            debitLine.setAccountCode(BANK_ACCOUNT);
            debitLine.setAmount(request.getAmount());
            debitLine.setDirection("DEBIT");

            LineRequest creditLine = new LineRequest();
            creditLine.setAccountCode(REVENUE_ACCOUNT);
            creditLine.setAmount(request.getAmount());
            creditLine.setDirection("CREDIT");

            entryRequest.setLines(List.of(debitLine, creditLine));

            // Use eventId as idempotency key — ties webhook to journal entry
            journalEntryService.createEntry(entryRequest, "webhook-" + request.getEventId());

            event.setStatus("PROCESSED");
            webhookEventRepository.save(event);

        } catch (DuplicateEventException ex) {
            throw ex;
        } catch (Exception ex) {
            // Journal entry creation failed — mark for retry
            event.setStatus("FAILED");
            webhookEventRepository.save(event);
            throw new RuntimeException("Failed to process payment: " + ex.getMessage(), ex);
        } finally {
            TenantContext.clear();
        }
    }

    @Override
    public boolean verifySignature(byte[] rawBody, String signatureHeader) {
        if (signatureHeader == null || !signatureHeader.startsWith("sha256=")) {
            return false;
        }

        String providedHash = signatureHeader.substring("sha256=".length());

        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec keySpec = new SecretKeySpec(
                    webhookSecret.getBytes(), "HmacSHA256");
            mac.init(keySpec);
            byte[] computedBytes = mac.doFinal(rawBody);
            String computedHash = HexFormat.of().formatHex(computedBytes);

            // Constant-time comparison to prevent timing attacks
            return MessageDigest.isEqual(
                    computedHash.getBytes(), providedHash.getBytes());

        } catch (Exception ex) {
            return false;
        }
    }
}
