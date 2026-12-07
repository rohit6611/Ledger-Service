package com.ledger.service;

import com.ledger.dto.BalanceResponse;
import com.ledger.dto.CreateEntryRequest;
import com.ledger.dto.EntryResponse;
import org.springframework.data.domain.Page;

public interface JournalEntryService {

    EntryResponse createEntry(CreateEntryRequest request, String idempotencyKey);

    EntryResponse getEntry(Long id);

    Page<EntryResponse> listEntries(String from, String to, int page, int size);

    EntryResponse reverseEntry(Long id);

    BalanceResponse getBalance(String accountCode, String asOfDate);
}
