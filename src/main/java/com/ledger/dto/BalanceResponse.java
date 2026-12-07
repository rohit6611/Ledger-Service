package com.ledger.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public class BalanceResponse {

    private String accountCode;
    private BigDecimal balance;
    private LocalDate asOfDate;
    private String tenantId;

    public BalanceResponse(String accountCode, BigDecimal balance, LocalDate asOfDate, String tenantId) {
        this.accountCode = accountCode;
        this.balance = balance;
        this.asOfDate = asOfDate;
        this.tenantId = tenantId;
    }

    public String getAccountCode() {
        return accountCode;
    }

    public void setAccountCode(String accountCode) {
        this.accountCode = accountCode;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public void setBalance(BigDecimal balance) {
        this.balance = balance;
    }

    public LocalDate getAsOfDate() {
        return asOfDate;
    }

    public void setAsOfDate(LocalDate asOfDate) {
        this.asOfDate = asOfDate;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }
}
