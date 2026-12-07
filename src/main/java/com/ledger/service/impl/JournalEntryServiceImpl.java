package com.ledger.service.impl;

import com.ledger.config.TenantContext;
import com.ledger.dto.*;
import com.ledger.entity.JournalEntry;
import com.ledger.entity.JournalEntryLine;
import com.ledger.exception.AlreadyReversedException;
import com.ledger.exception.EntryNotFoundException;
import com.ledger.exception.UnbalancedEntryException;
import com.ledger.repository.JournalEntryRepository;
import com.ledger.service.JournalEntryService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class JournalEntryServiceImpl implements JournalEntryService {

    private final JournalEntryRepository entryRepository;

    public JournalEntryServiceImpl(JournalEntryRepository entryRepository) {
        this.entryRepository = entryRepository;
    }


    @Override
    @Transactional
    public EntryResponse createEntry(CreateEntryRequest request, String idempotencyKey) {
        String tenantId = TenantContext.getTenantId();

        // Check for existing entry with same idempotency key (fast path for retries)
        Optional<JournalEntry> existing = entryRepository
                .findByTenantIdAndIdempotencyKey(tenantId, idempotencyKey);
        if (existing.isPresent()) {
            return toResponse(existing.get());
        }

        validateBalance(request.getLines());

        JournalEntry entry = new JournalEntry();
        entry.setTenantId(tenantId);
        entry.setIdempotencyKey(idempotencyKey);
        entry.setEntryDate(request.getEntryDate());
        entry.setDescription(request.getDescription());

        for (LineRequest lineReq : request.getLines()) {
            JournalEntryLine line = new JournalEntryLine();
            line.setAccountCode(lineReq.getAccountCode());
            line.setAmount(lineReq.getAmount());
            line.setDirection(lineReq.getDirection());
            entry.addLine(line);
        }

        // UNIQUE constraint on (tenant_id, idempotency_key) is the real guard
        // against concurrent duplicates — if two threads pass the check above,
        // one INSERT succeeds and the other gets DataIntegrityViolationException
        JournalEntry saved = entryRepository.save(entry);
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public EntryResponse getEntry(Long id) {
        String tenantId = TenantContext.getTenantId();

        JournalEntry entry = entryRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new EntryNotFoundException("Journal entry not found"));

        return toResponse(entry);
    }

    // ==================== LIST ENTRIES ====================

    @Override
    @Transactional(readOnly = true)
    public Page<EntryResponse> listEntries(String from, String to, int page, int size) {
        String tenantId = TenantContext.getTenantId();
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by("entryDate").descending());

        Page<JournalEntry> entries;

        if (from != null && to != null) {
            LocalDate fromDate = LocalDate.parse(from);
            LocalDate toDate = LocalDate.parse(to);
            entries = entryRepository.findByTenantIdAndEntryDateBetween(
                    tenantId, fromDate, toDate, pageRequest);
        } else {
            entries = entryRepository.findByTenantId(tenantId, pageRequest);
        }

        return entries.map(this::toResponse);
    }

    @Override
    @Transactional
    public EntryResponse reverseEntry(Long id) {
        String tenantId = TenantContext.getTenantId();

        JournalEntry original = entryRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new EntryNotFoundException("Journal entry not found"));

        if (original.isReversed()) {
            throw new AlreadyReversedException("Entry has already been reversed");
        }

        JournalEntry reversal = new JournalEntry();
        reversal.setTenantId(tenantId);
        reversal.setIdempotencyKey("reversal-of-" + original.getId());
        reversal.setEntryDate(LocalDate.now());
        reversal.setDescription("Reversal of: " + original.getDescription());
        reversal.setOriginalEntryId(original.getId());

        for (JournalEntryLine originalLine : original.getLines()) {
            JournalEntryLine reversedLine = new JournalEntryLine();
            reversedLine.setAccountCode(originalLine.getAccountCode());
            reversedLine.setAmount(originalLine.getAmount());
            reversedLine.setDirection(
                    "DEBIT".equals(originalLine.getDirection()) ? "CREDIT" : "DEBIT"
            );
            reversal.addLine(reversedLine);
        }

        original.setReversed(true);
        entryRepository.save(original);

        JournalEntry savedReversal = entryRepository.save(reversal);
        return toResponse(savedReversal);
    }


    @Override
    @Transactional(readOnly = true)
    public BalanceResponse getBalance(String accountCode, String asOfDate) {
        String tenantId = TenantContext.getTenantId();

        BigDecimal balance;
        LocalDate asOf;

        if (asOfDate != null) {
            asOf = LocalDate.parse(asOfDate);
            balance = entryRepository.calculateBalanceAsOf(accountCode, tenantId, asOf);
        } else {
            asOf = null;
            balance = entryRepository.calculateBalance(accountCode, tenantId);
        }

        return new BalanceResponse(accountCode, balance, asOf, tenantId);
    }

    private void validateBalance(List<LineRequest> lines) {
        if (lines.size() < 2) {
            throw new UnbalancedEntryException("A journal entry must have at least 2 lines");
        }

        BigDecimal totalDebits = BigDecimal.ZERO;
        BigDecimal totalCredits = BigDecimal.ZERO;

        for (LineRequest line : lines) {
            if ("DEBIT".equals(line.getDirection())) {
                totalDebits = totalDebits.add(line.getAmount());
            } else if ("CREDIT".equals(line.getDirection())) {
                totalCredits = totalCredits.add(line.getAmount());
            }
        }

        if (totalDebits.compareTo(totalCredits) != 0) {
            throw new UnbalancedEntryException(
                    "Entry is not balanced. Total debits (" + totalDebits +
                    ") do not equal total credits (" + totalCredits + ")"
            );
        }
    }


    private EntryResponse toResponse(JournalEntry entry) {
        EntryResponse response = new EntryResponse();
        response.setId(entry.getId());
        response.setTenantId(entry.getTenantId());
        response.setEntryDate(entry.getEntryDate());
        response.setDescription(entry.getDescription());
        response.setOriginalEntryId(entry.getOriginalEntryId());
        response.setReversed(entry.isReversed());
        response.setCreatedAt(entry.getCreatedAt());

        List<LineResponse> lineResponses = entry.getLines().stream()
                .map(this::toLineResponse)
                .collect(Collectors.toList());
        response.setLines(lineResponses);

        return response;
    }

    private LineResponse toLineResponse(JournalEntryLine line) {
        LineResponse response = new LineResponse();
        response.setId(line.getId());
        response.setAccountCode(line.getAccountCode());
        response.setAmount(line.getAmount());
        response.setDirection(line.getDirection());
        return response;
    }
}
