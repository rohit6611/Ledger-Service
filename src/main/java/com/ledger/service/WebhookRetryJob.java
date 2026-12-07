package com.ledger.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledger.config.TenantContext;
import com.ledger.dto.CreateEntryRequest;
import com.ledger.dto.LineRequest;
import com.ledger.dto.WebhookRequest;
import com.ledger.entity.WebhookEvent;
import com.ledger.repository.WebhookEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

@Component
public class WebhookRetryJob {

    private static final Logger log = LoggerFactory.getLogger(WebhookRetryJob.class);

    private final WebhookEventRepository webhookEventRepository;
    private final JournalEntryService journalEntryService;
    private final ObjectMapper objectMapper;

    private static final String BANK_ACCOUNT = "1000-BANK";
    private static final String REVENUE_ACCOUNT = "4000-REVENUE";

    public WebhookRetryJob(WebhookEventRepository webhookEventRepository,
                            JournalEntryService journalEntryService,
                            ObjectMapper objectMapper) {
        this.webhookEventRepository = webhookEventRepository;
        this.journalEntryService = journalEntryService;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelay = 60000)
    public void retryFailedWebhooks() {
        List<WebhookEvent> failedEvents = webhookEventRepository.findByStatus("FAILED");

        for (WebhookEvent event : failedEvents) {
            try {
                WebhookRequest request = objectMapper.readValue(
                        event.getPayload(), WebhookRequest.class);

                TenantContext.setTenantId(event.getTenantId());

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

                journalEntryService.createEntry(entryRequest, "webhook-" + request.getEventId());

                event.setStatus("PROCESSED");
                webhookEventRepository.save(event);
                log.info("Retried and processed webhook event: {}", event.getEventId());

            } catch (Exception ex) {
                log.warn("Retry failed for webhook event: {}. Reason: {}",
                        event.getEventId(), ex.getMessage());
            } finally {
                TenantContext.clear();
            }
        }
    }
}
