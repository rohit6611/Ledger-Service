package com.ledger.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledger.config.CachedBodyRequestWrapper;
import com.ledger.dto.WebhookRequest;
import com.ledger.exception.InvalidSignatureException;
import com.ledger.service.WebhookService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/webhooks")
public class WebhookController {

    private final WebhookService webhookService;
    private final ObjectMapper objectMapper;

    public WebhookController(WebhookService webhookService, ObjectMapper objectMapper) {
        this.webhookService = webhookService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/payments")
    public ResponseEntity<Map<String, String>> handlePayment(
            @RequestHeader("X-Signature") String signature,
            HttpServletRequest request) {

        // Step 1: Get raw body bytes from the cached wrapper
        if (!(request instanceof CachedBodyRequestWrapper)) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", "Request body not cached"));
        }

        byte[] rawBody = ((CachedBodyRequestWrapper) request).getCachedBody();

        // Step 2: Verify HMAC signature against RAW bytes (not parsed object)
        if (!webhookService.verifySignature(rawBody, signature)) {
            throw new InvalidSignatureException("Invalid webhook signature");
        }

        // Step 3: Parse the JSON body (now that we trust it)
        WebhookRequest webhookRequest;
        try {
            webhookRequest = objectMapper.readValue(rawBody, WebhookRequest.class);
        } catch (Exception ex) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Invalid request body"));
        }

        // Step 4: Process the payment — returns 200 only after DB commit
        webhookService.processPayment(webhookRequest, new String(rawBody));

        return ResponseEntity.ok(Map.of("message", "Payment processed"));
    }
}
