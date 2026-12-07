package com.ledger.repository;

import com.ledger.entity.JournalEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {

    Optional<JournalEntry> findByIdAndTenantId(Long id, String tenantId);

    Optional<JournalEntry> findByTenantIdAndIdempotencyKey(String tenantId, String idempotencyKey);

    Page<JournalEntry> findByTenantId(String tenantId, Pageable pageable);

    Page<JournalEntry> findByTenantIdAndEntryDateBetween(
            String tenantId, LocalDate from, LocalDate to, Pageable pageable);

    @Query("SELECT COALESCE(SUM(CASE WHEN l.direction = 'DEBIT' THEN l.amount ELSE 0 END), 0) - " +
           "COALESCE(SUM(CASE WHEN l.direction = 'CREDIT' THEN l.amount ELSE 0 END), 0) " +
           "FROM JournalEntryLine l JOIN l.journalEntry e " +
           "WHERE l.accountCode = :accountCode AND e.tenantId = :tenantId")
    BigDecimal calculateBalance(@Param("accountCode") String accountCode,
                                @Param("tenantId") String tenantId);

    @Query("SELECT COALESCE(SUM(CASE WHEN l.direction = 'DEBIT' THEN l.amount ELSE 0 END), 0) - " +
           "COALESCE(SUM(CASE WHEN l.direction = 'CREDIT' THEN l.amount ELSE 0 END), 0) " +
           "FROM JournalEntryLine l JOIN l.journalEntry e " +
           "WHERE l.accountCode = :accountCode AND e.tenantId = :tenantId AND e.entryDate <= :asOfDate")
    BigDecimal calculateBalanceAsOf(@Param("accountCode") String accountCode,
                                    @Param("tenantId") String tenantId,
                                    @Param("asOfDate") LocalDate asOfDate);
}
