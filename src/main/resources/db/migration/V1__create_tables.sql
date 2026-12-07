-- Journal Entries table
CREATE TABLE journal_entries (
    id                      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id               VARCHAR(100) NOT NULL,
    idempotency_key         VARCHAR(255) NOT NULL,
    entry_date              DATE NOT NULL,
    description             VARCHAR(500) NOT NULL,
    original_entry_id       BIGINT,
    created_at              TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_reversed             BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uk_tenant_idempotency UNIQUE (tenant_id, idempotency_key),
    CONSTRAINT fk_original_entry FOREIGN KEY (original_entry_id) REFERENCES journal_entries(id)
);

-- Journal Entry Lines table
CREATE TABLE journal_entry_lines (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entry_id        BIGINT NOT NULL,
    account_code    VARCHAR(100) NOT NULL,
    amount          DECIMAL(19, 2) NOT NULL,
    direction       VARCHAR(10) NOT NULL,

    CONSTRAINT fk_entry FOREIGN KEY (entry_id) REFERENCES journal_entries(id),
    CONSTRAINT chk_direction CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT chk_amount_positive CHECK (amount > 0)
);

-- Webhook Events table
CREATE TABLE webhook_events (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id        VARCHAR(255) NOT NULL,
    tenant_id       VARCHAR(100) NOT NULL,
    payload         TEXT NOT NULL,
    status          VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_event_id UNIQUE (event_id),
    CONSTRAINT chk_status CHECK (status IN ('PENDING', 'PROCESSED', 'FAILED'))
);

-- Indexes for common queries
CREATE INDEX idx_entries_tenant ON journal_entries(tenant_id);
CREATE INDEX idx_entries_tenant_date ON journal_entries(tenant_id, entry_date);
CREATE INDEX idx_lines_account ON journal_entry_lines(account_code);
CREATE INDEX idx_lines_entry ON journal_entry_lines(entry_id);
CREATE INDEX idx_webhook_status ON webhook_events(status);
