package com.ledger.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public class EntryResponse {

    private Long id;
    private String tenantId;
    private LocalDate entryDate;
    private String description;
    private Long originalEntryId;
    private boolean isReversed;
    private Instant createdAt;
    private List<LineResponse> lines;

    // --- getters and setters ---

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public LocalDate getEntryDate() {
        return entryDate;
    }

    public void setEntryDate(LocalDate entryDate) {
        this.entryDate = entryDate;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Long getOriginalEntryId() {
        return originalEntryId;
    }

    public void setOriginalEntryId(Long originalEntryId) {
        this.originalEntryId = originalEntryId;
    }

    public boolean isReversed() {
        return isReversed;
    }

    public void setReversed(boolean reversed) {
        isReversed = reversed;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public List<LineResponse> getLines() {
        return lines;
    }

    public void setLines(List<LineResponse> lines) {
        this.lines = lines;
    }
}
