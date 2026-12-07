package com.ledger.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;


public class CreateEntryRequest {

    @NotNull(message = "entryDate is required")
    private LocalDate entryDate;

    @NotBlank(message = "description is required")
    private String description;

    @NotEmpty(message = "at least two lines are required")
    @Valid
    private List<LineRequest> lines;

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

    public List<LineRequest> getLines() {
        return lines;
    }

    public void setLines(List<LineRequest> lines) {
        this.lines = lines;
    }
}
