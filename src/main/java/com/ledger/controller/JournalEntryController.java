package com.ledger.controller;

import com.ledger.dto.CreateEntryRequest;
import com.ledger.dto.EntryResponse;
import com.ledger.service.JournalEntryService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/journal-entries")
public class JournalEntryController {

    private final JournalEntryService journalEntryService;

    public JournalEntryController(JournalEntryService journalEntryService) {
        this.journalEntryService = journalEntryService;
    }

    @PostMapping
    public ResponseEntity<EntryResponse> createEntry(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateEntryRequest request) {

        EntryResponse response = journalEntryService.createEntry(request, idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<Page<EntryResponse>> listEntries(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        Page<EntryResponse> entries = journalEntryService.listEntries(from, to, page, size);
        return ResponseEntity.ok(entries);
    }

    @GetMapping("/{id}")
    public ResponseEntity<EntryResponse> getEntry(@PathVariable Long id) {

        EntryResponse response = journalEntryService.getEntry(id);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{id}/reverse")
    public ResponseEntity<EntryResponse> reverseEntry(@PathVariable Long id) {

        EntryResponse response = journalEntryService.reverseEntry(id);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
