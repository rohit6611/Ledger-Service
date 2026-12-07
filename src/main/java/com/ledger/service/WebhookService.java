package com.ledger.service;

import com.ledger.dto.WebhookRequest;

public interface WebhookService {

    void processPayment(WebhookRequest request, String rawPayload);

    boolean verifySignature(byte[] rawBody, String signatureHeader);
}
