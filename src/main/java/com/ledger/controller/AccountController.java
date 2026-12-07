package com.ledger.controller;

import com.ledger.dto.BalanceResponse;
import com.ledger.service.JournalEntryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final JournalEntryService journalEntryService;

    public AccountController(JournalEntryService journalEntryService) {
        this.journalEntryService = journalEntryService;
    }

    @GetMapping("/{accountCode}/balance")
    public ResponseEntity<BalanceResponse> getBalance(
            @PathVariable String accountCode,
            @RequestParam(required = false) String asOf) {

        BalanceResponse response = journalEntryService.getBalance(accountCode, asOf);
        return ResponseEntity.ok(response);
    }
}
