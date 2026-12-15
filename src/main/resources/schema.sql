-- =========================================================================
-- Accounting schema — MySQL DDL
-- Idempotent: safe to re-run on every startup
-- =========================================================================

-- 1. companies ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS companies (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,
    name                    VARCHAR(255) NOT NULL,
    legal_name              VARCHAR(255) NOT NULL,
    email                   VARCHAR(255) NOT NULL,
    phone                   VARCHAR(255) NOT NULL,
    address                 VARCHAR(255) NOT NULL,
    city                    VARCHAR(255) NOT NULL,
    province                VARCHAR(255) NOT NULL,
    postal_code             VARCHAR(255) NOT NULL,
    country                 VARCHAR(255) NOT NULL,
    business_number         VARCHAR(255) NULL,
    gst_number              VARCHAR(255) NULL,
    qst_number              VARCHAR(255) NULL,
    currency                VARCHAR(3)   NOT NULL,
    default_tax_province    VARCHAR(2)   NOT NULL,
    fiscal_year_start_month INT          NOT NULL,
    posted_journal_editing_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    logo_data               MEDIUMBLOB   NULL,
    logo_content_type       VARCHAR(100) NULL,
    created_at              DATETIME(6)  NOT NULL,
    updated_at              DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_companies_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 2. app_users ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    company_id    BIGINT       NOT NULL,
    full_name     VARCHAR(255) NOT NULL,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    short_id      VARCHAR(7)   NULL,
    role          VARCHAR(32)  NOT NULL,
    enabled       BIT(1)       NOT NULL DEFAULT 1,
    created_at    DATETIME(6)  NOT NULL,
    updated_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_app_users_email (email),
    UNIQUE KEY uk_app_users_short_id (short_id),
    KEY idx_app_users_company (company_id),
    CONSTRAINT fk_app_users_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 2. user_company_memberships ---------------------------------------------
CREATE TABLE IF NOT EXISTS user_company_memberships (
    user_id    BIGINT NOT NULL,
    company_id BIGINT NOT NULL,
    role       VARCHAR(32) NOT NULL DEFAULT 'AUDITOR',
    PRIMARY KEY (user_id, company_id),
    KEY idx_user_company_memberships_company (company_id),
    CONSTRAINT fk_user_company_memberships_user FOREIGN KEY (user_id) REFERENCES app_users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_company_memberships_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3. customers ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS customers (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    company_id      BIGINT       NOT NULL,
    name            VARCHAR(255) NOT NULL,
    email           VARCHAR(255) NOT NULL,
    business_name   VARCHAR(255) NOT NULL,
    address         VARCHAR(255) NOT NULL,
    city            VARCHAR(255) NOT NULL,
    province        VARCHAR(255) NOT NULL,
    postal_code     VARCHAR(255) NOT NULL,
    country         VARCHAR(255) NOT NULL,
    business_number VARCHAR(255) NULL,
    gst_number      VARCHAR(255) NULL,
    qst_number      VARCHAR(255) NULL,
    company_name    VARCHAR(255) NULL,
    title           VARCHAR(255) NULL,
    first_name      VARCHAR(255) NULL,
    middle_initial  VARCHAR(255) NULL,
    last_name       VARCHAR(255) NULL,
    job_title       VARCHAR(255) NULL,
    main_phone      VARCHAR(255) NULL,
    work_phone      VARCHAR(255) NULL,
    mobile_phone    VARCHAR(255) NULL,
    fax             VARCHAR(255) NULL,
    website         VARCHAR(255) NULL,
    secondary_email VARCHAR(255) NULL,
    cc_email        VARCHAR(255) NULL,
    ship_to_address VARCHAR(1000) NULL,
    account_number  VARCHAR(255) NULL,
    payment_terms   VARCHAR(255) NULL,
    billing_rate_level VARCHAR(255) NULL,
    print_on_cheque_as VARCHAR(255) NULL,
    credit_limit    DECIMAL(19, 2) NULL,
    tax_return_type VARCHAR(255) NULL,
    tax_reporting_period VARCHAR(255) NULL,
    tax_period_ending VARCHAR(255) NULL,
    tax_label       VARCHAR(255) NULL,
    sales_tax_registration_number VARCHAR(255) NULL,
    sales_tax_account_id BIGINT NULL,
    purchase_tax_account_id BIGINT NULL,
    track_sales_tax_separately BOOLEAN NOT NULL DEFAULT FALSE,
    track_purchase_tax_separately BOOLEAN NOT NULL DEFAULT FALSE,
    tax_on_other_taxes BOOLEAN NOT NULL DEFAULT FALSE,
    tax_included_on_sales BOOLEAN NOT NULL DEFAULT FALSE,
    notes           VARCHAR(2000) NULL,
    inactive        BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      DATETIME(6)  NOT NULL,
    updated_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customers_company_email (company_id, email),
    KEY idx_customers_company (company_id),
    CONSTRAINT fk_customers_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 4. chart_of_accounts ----------------------------------------------------
CREATE TABLE IF NOT EXISTS chart_of_accounts (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    company_id     BIGINT       NOT NULL,
    account_number VARCHAR(255) NOT NULL,
    account_name   VARCHAR(255) NOT NULL,
    account_type   VARCHAR(32)  NOT NULL,
    description    VARCHAR(255) NOT NULL,
    is_active      BIT(1)       NOT NULL,
    created_at     DATETIME(6)  NOT NULL,
    updated_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chart_of_accounts_company_number (company_id, account_number),
    KEY idx_chart_of_accounts_company (company_id),
    CONSTRAINT fk_chart_of_accounts_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 5. tax_agencies ---------------------------------------------------------
CREATE TABLE IF NOT EXISTS tax_agencies (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    company_id     BIGINT       NOT NULL,
    code           VARCHAR(255) NOT NULL,
    name           VARCHAR(255) NOT NULL,
    address        VARCHAR(500) NULL,
    website        VARCHAR(255) NULL,
    account_number VARCHAR(255) NULL,
    is_active      BIT(1)       NOT NULL DEFAULT 1,
    created_at     DATETIME(6)  NOT NULL,
    updated_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tax_agencies_company_code (company_id, code),
    KEY idx_tax_agencies_company (company_id),
    CONSTRAINT fk_tax_agencies_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 6. invoices -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS invoices (
    id             BIGINT         NOT NULL AUTO_INCREMENT,
    company_id     BIGINT         NOT NULL,
    invoice_number VARCHAR(255)   NOT NULL,
    customer_id    BIGINT         NOT NULL,
    invoice_date   DATE           NOT NULL,
    due_date       DATE           NOT NULL,
    status         VARCHAR(32)    NOT NULL,
    tax_regime     VARCHAR(30)    NULL,
    subtotal       DECIMAL(19, 2) NOT NULL,
    gst_amount     DECIMAL(19, 2) NOT NULL,
    hst_amount     DECIMAL(19, 2) NOT NULL,
    qst_amount     DECIMAL(19, 2) NOT NULL,
    other_tax_amount DECIMAL(19, 2) NOT NULL DEFAULT 0,
    total_amount   DECIMAL(19, 2) NOT NULL,
    paid_amount    DECIMAL(19, 2) NULL,
    opening_paid_amount DECIMAL(19, 2) NOT NULL DEFAULT 0,
    notes          VARCHAR(1000)  NULL,
    cancellation_reason VARCHAR(1000) NULL,
    cancelled_at   DATETIME(6)    NULL,
    created_at     DATETIME(6)    NOT NULL,
    updated_at     DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_invoices_company_number (company_id, invoice_number),
    KEY idx_invoices_company (company_id),
    KEY idx_invoices_customer (customer_id),
    KEY idx_invoices_status (status),
    KEY idx_invoices_date (invoice_date),
    CONSTRAINT fk_invoices_customer FOREIGN KEY (customer_id) REFERENCES customers (id),
    CONSTRAINT fk_invoices_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS invoice_final_pdfs (
    invoice_id BIGINT NOT NULL,
    pdf_data LONGBLOB NOT NULL,
    pdf_sha256 CHAR(64) NULL,
    created_by VARCHAR(255) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (invoice_id),
    CONSTRAINT fk_invoice_final_pdfs_invoice FOREIGN KEY (invoice_id)
        REFERENCES invoices (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Company-owned DOCX templates used to render invoice PDFs.
CREATE TABLE IF NOT EXISTS invoice_templates (
    id              VARCHAR(36)  NOT NULL,
    company_id      BIGINT       NOT NULL,
    name            VARCHAR(120) NOT NULL,
    language_tag    VARCHAR(35)  NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    template_data   MEDIUMBLOB   NOT NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_invoice_templates_company_language_name (company_id, language_tag, name),
    KEY idx_invoice_templates_company (company_id),
    CONSTRAINT fk_invoice_templates_company FOREIGN KEY (company_id) REFERENCES companies (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS credit_notes (
    id               BIGINT         NOT NULL AUTO_INCREMENT,
    company_id       BIGINT         NOT NULL,
    invoice_id       BIGINT         NOT NULL,
    credit_note_number VARCHAR(255) NOT NULL,
    credit_note_date DATE           NOT NULL,
    status           VARCHAR(32)    NOT NULL,
    reason           VARCHAR(1000)  NOT NULL,
    subtotal         DECIMAL(19, 2) NOT NULL,
    gst_amount       DECIMAL(19, 2) NOT NULL,
    hst_amount       DECIMAL(19, 2) NOT NULL,
    qst_amount       DECIMAL(19, 2) NOT NULL,
    other_tax_amount DECIMAL(19, 2) NOT NULL DEFAULT 0,
    total_amount     DECIMAL(19, 2) NOT NULL,
    issued_at        DATETIME(6)    NULL,
    created_at       DATETIME(6)    NOT NULL,
    updated_at       DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_credit_notes_company_number (company_id, credit_note_number),
    KEY idx_credit_notes_company (company_id),
    KEY idx_credit_notes_invoice (invoice_id),
    CONSTRAINT fk_credit_notes_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_credit_notes_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS credit_note_line_items (
    id             BIGINT         NOT NULL AUTO_INCREMENT,
    credit_note_id BIGINT         NOT NULL,
    description    VARCHAR(500)   NOT NULL,
    line_number    INTEGER        NOT NULL,
    quantity       DECIMAL(19, 2) NOT NULL,
    unit_price     DECIMAL(19, 2) NOT NULL,
    total          DECIMAL(19, 2) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_credit_note_lines_note (credit_note_id),
    CONSTRAINT fk_credit_note_lines_note FOREIGN KEY (credit_note_id)
        REFERENCES credit_notes (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS credit_note_refunds (
    id               BIGINT         NOT NULL AUTO_INCREMENT,
    company_id       BIGINT         NOT NULL,
    credit_note_id   BIGINT         NOT NULL,
    bank_account_id  BIGINT         NOT NULL,
    amount           DECIMAL(19, 2) NOT NULL,
    refund_date      DATE           NOT NULL,
    payment_method   VARCHAR(32)    NOT NULL,
    transaction_id   VARCHAR(255)   NULL,
    reason           VARCHAR(1000)  NOT NULL,
    created_at       DATETIME(6)    NOT NULL,
    updated_at       DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_credit_note_refunds_company_reference (company_id, transaction_id),
    KEY idx_credit_note_refunds_note (credit_note_id),
    KEY idx_credit_note_refunds_company_date (company_id, refund_date),
    CONSTRAINT fk_credit_note_refunds_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_credit_note_refunds_note FOREIGN KEY (credit_note_id) REFERENCES credit_notes (id),
    CONSTRAINT fk_credit_note_refunds_bank FOREIGN KEY (bank_account_id) REFERENCES chart_of_accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS credit_note_allocations (
    id                 BIGINT         NOT NULL AUTO_INCREMENT,
    company_id         BIGINT         NOT NULL,
    credit_note_id     BIGINT         NOT NULL,
    target_invoice_id  BIGINT         NOT NULL,
    amount             DECIMAL(19, 2) NOT NULL,
    allocation_date    DATE           NOT NULL,
    reversal_date      DATE           NULL,
    reversal_reason    VARCHAR(1000)  NULL,
    created_at         DATETIME(6)    NOT NULL,
    updated_at         DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_credit_note_allocations_note (credit_note_id),
    KEY idx_credit_note_allocations_target (target_invoice_id),
    KEY idx_credit_note_allocations_company_date (company_id, allocation_date),
    CONSTRAINT fk_credit_note_allocations_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_credit_note_allocations_note FOREIGN KEY (credit_note_id) REFERENCES credit_notes (id),
    CONSTRAINT fk_credit_note_allocations_target FOREIGN KEY (target_invoice_id) REFERENCES invoices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 7. line_items -----------------------------------------------------------
CREATE TABLE IF NOT EXISTS line_items (
    id          BIGINT         NOT NULL AUTO_INCREMENT,
    invoice_id  BIGINT         NOT NULL,
    description VARCHAR(255)   NOT NULL,
    quantity    DECIMAL(19, 2) NOT NULL,
    unit_price  DECIMAL(19, 2) NOT NULL,
    total       DECIMAL(19, 2) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_line_items_invoice (invoice_id),
    CONSTRAINT fk_line_items_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 6. payments -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payments (
    id              BIGINT         NOT NULL AUTO_INCREMENT,
    company_id      BIGINT         NOT NULL,
    invoice_id      BIGINT         NOT NULL,
    bank_account_id BIGINT         NULL,
    ar_account_id   BIGINT         NULL,
    amount          DECIMAL(19, 2) NOT NULL,
    payment_date    DATE           NOT NULL,
    payment_method  VARCHAR(32)    NOT NULL,
    status          VARCHAR(32)    NOT NULL,
    transaction_id  VARCHAR(255)   NOT NULL,
    notes           VARCHAR(500)   NULL,
    created_at      DATETIME(6)    NOT NULL,
    updated_at      DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_payments_company (company_id),
    KEY idx_payments_invoice (invoice_id),
    KEY idx_payments_bank_account (bank_account_id),
    KEY idx_payments_ar_account (ar_account_id),
    KEY idx_payments_status (status),
    KEY idx_payments_date (payment_date),
    CONSTRAINT fk_payments_invoice      FOREIGN KEY (invoice_id)      REFERENCES invoices          (id),
    CONSTRAINT fk_payments_bank_account FOREIGN KEY (bank_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_payments_ar_account FOREIGN KEY (ar_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_payments_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 7. general_journals -----------------------------------------------------
CREATE TABLE IF NOT EXISTS general_journals (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    company_id     BIGINT       NOT NULL,
    journal_number VARCHAR(255) NOT NULL,
    journal_date   DATE         NOT NULL,
    narrative      VARCHAR(255) NOT NULL,
    reference      VARCHAR(500) NULL,
    status         VARCHAR(32)  NOT NULL,
    posted_date    DATETIME(6)  NULL,
    posted_by      VARCHAR(500) NULL,
    created_at     DATETIME(6)  NOT NULL,
    updated_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_general_journals_company_number (company_id, journal_number),
    KEY idx_general_journals_company (company_id),
    KEY idx_general_journals_status (status),
    KEY idx_general_journals_date (journal_date),
    KEY idx_general_journals_reference (reference),
    CONSTRAINT fk_general_journals_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 8. journal_entries ------------------------------------------------------
CREATE TABLE IF NOT EXISTS journal_entries (
    id          BIGINT         NOT NULL AUTO_INCREMENT,
    journal_id  BIGINT         NOT NULL,
    account_id  BIGINT         NOT NULL,
    customer_id BIGINT         NULL,
    vendor_id   BIGINT         NULL,
    tax_agency_id BIGINT       NULL,
    tax_item_id BIGINT         NULL,
    tax_rate_snapshot DECIMAL(7, 5) NULL,
    tax_for_sales_snapshot BOOLEAN NULL,
    tax_for_purchases_snapshot BOOLEAN NULL,
    tax_sales_return_line_snapshot VARCHAR(20) NULL,
    tax_purchase_return_line_snapshot VARCHAR(20) NULL,
    tax_agency_snapshot_id BIGINT NULL,
    tax_payable_account_snapshot_id BIGINT NULL,
    tax_itc_account_snapshot_id BIGINT NULL,
    debit       DECIMAL(19, 2) NOT NULL,
    credit      DECIMAL(19, 2) NOT NULL,
    cleared     BOOLEAN        NOT NULL DEFAULT FALSE,
    description VARCHAR(500)   NULL,
    line_number INT            NOT NULL,
    PRIMARY KEY (id),
    KEY idx_journal_entries_journal (journal_id),
    KEY idx_journal_entries_account (account_id),
    KEY idx_journal_entries_customer (customer_id),
    KEY idx_journal_entries_vendor (vendor_id),
    KEY idx_journal_entries_tax_agency (tax_agency_id),
    KEY idx_journal_entries_tax_item (tax_item_id),
    CONSTRAINT fk_journal_entries_journal FOREIGN KEY (journal_id) REFERENCES general_journals (id) ON DELETE CASCADE,
    CONSTRAINT fk_journal_entries_account FOREIGN KEY (account_id) REFERENCES chart_of_accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 9. general_ledger -------------------------------------------------------
CREATE TABLE IF NOT EXISTS general_ledger (
    id             BIGINT         NOT NULL AUTO_INCREMENT,
    company_id     BIGINT         NOT NULL,
    account_id     BIGINT         NOT NULL,
    debit_balance  DECIMAL(19, 2) NOT NULL,
    credit_balance DECIMAL(19, 2) NOT NULL,
    balance        DECIMAL(19, 2) NOT NULL,
    last_updated   DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_general_ledger_company (company_id),
    KEY idx_general_ledger_account (account_id),
    CONSTRAINT fk_general_ledger_account FOREIGN KEY (account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_general_ledger_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 10. tax_items -----------------------------------------------------------
CREATE TABLE IF NOT EXISTS tax_items (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    company_id          BIGINT        NOT NULL,
    code                VARCHAR(255)  NOT NULL,
    name                VARCHAR(255)  NOT NULL,
    rate                DECIMAL(7, 5) NOT NULL,
    agency_id           BIGINT        NOT NULL,
    payable_account_id  BIGINT        NULL,
    itc_account_id      BIGINT        NULL,
    for_sales           BIT(1)        NOT NULL,
    for_purchases       BIT(1)        NOT NULL,
    sales_return_line   VARCHAR(20)   NULL,
    purchase_return_line VARCHAR(20)  NULL,
    is_active           BIT(1)        NOT NULL DEFAULT 1,
    created_at          DATETIME(6)   NOT NULL,
    updated_at          DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tax_items_company_code (company_id, code),
    KEY idx_tax_items_company (company_id),
    KEY idx_tax_items_agency (agency_id),
    CONSTRAINT fk_tax_items_agency  FOREIGN KEY (agency_id)          REFERENCES tax_agencies      (id),
    CONSTRAINT fk_tax_items_payable FOREIGN KEY (payable_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_tax_items_itc     FOREIGN KEY (itc_account_id)     REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_tax_items_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 10a. tax_groups ---------------------------------------------------------
CREATE TABLE IF NOT EXISTS tax_groups (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    company_id  BIGINT       NOT NULL,
    code        VARCHAR(255) NOT NULL,
    name        VARCHAR(255) NOT NULL,
    is_active   BIT(1)       NOT NULL DEFAULT 1,
    created_at  DATETIME(6)  NOT NULL,
    updated_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tax_groups_company_code (company_id, code),
    KEY idx_tax_groups_company (company_id),
    CONSTRAINT fk_tax_groups_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 10b. tax_group_items ----------------------------------------------------
CREATE TABLE IF NOT EXISTS tax_group_items (
    tax_group_id BIGINT NOT NULL,
    tax_item_id  BIGINT NOT NULL,
    KEY idx_tgi_group (tax_group_id),
    KEY idx_tgi_item (tax_item_id),
    CONSTRAINT fk_tgi_group FOREIGN KEY (tax_group_id) REFERENCES tax_groups (id),
    CONSTRAINT fk_tgi_item  FOREIGN KEY (tax_item_id)  REFERENCES tax_items  (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 10c. tax_codes ----------------------------------------------------------
CREATE TABLE IF NOT EXISTS tax_codes (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,
    company_id              BIGINT       NOT NULL,
    code                    VARCHAR(255) NOT NULL,
    name                    VARCHAR(255) NOT NULL,
    sales_tax_group_id      BIGINT       NULL,
    purchase_tax_group_id   BIGINT       NULL,
    is_active               BIT(1)       NOT NULL DEFAULT 1,
    created_at              DATETIME(6)  NOT NULL,
    updated_at              DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tax_codes_company_code (company_id, code),
    KEY idx_tax_codes_company (company_id),
    CONSTRAINT fk_tax_codes_sales_group    FOREIGN KEY (sales_tax_group_id)    REFERENCES tax_groups (id),
    CONSTRAINT fk_tax_codes_purchase_group FOREIGN KEY (purchase_tax_group_id) REFERENCES tax_groups (id),
    CONSTRAINT fk_tax_codes_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 11. tax_filing_periods --------------------------------------------------
CREATE TABLE IF NOT EXISTS tax_filing_periods (
    id                  BIGINT         NOT NULL AUTO_INCREMENT,
    company_id          BIGINT         NOT NULL,
    agency_id           BIGINT         NOT NULL,
    period_start        DATE           NOT NULL,
    period_end          DATE           NOT NULL,
    status              VARCHAR(32)    NOT NULL,
    tax_collected       DECIMAL(19, 2) NOT NULL,
    tax_itc             DECIMAL(19, 2) NOT NULL,
    net_owing           DECIMAL(19, 2) NOT NULL,
    filed_date          DATE           NULL,
    paid_date           DATE           NULL,
    filing_journal_id   BIGINT         NULL,
    payment_journal_id  BIGINT         NULL,
    notes               VARCHAR(1000)  NULL,
    created_at          DATETIME(6)    NOT NULL,
    updated_at          DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_tax_filing_periods_company (company_id),
    KEY idx_tax_filing_periods_agency (agency_id),
    KEY idx_tax_filing_periods_status (status),
    CONSTRAINT fk_tax_filing_periods_agency          FOREIGN KEY (agency_id)          REFERENCES tax_agencies     (id),
    CONSTRAINT fk_tax_filing_periods_filing_journal  FOREIGN KEY (filing_journal_id)  REFERENCES general_journals (id),
    CONSTRAINT fk_tax_filing_periods_payment_journal FOREIGN KEY (payment_journal_id) REFERENCES general_journals (id),
    CONSTRAINT fk_tax_filing_periods_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Filed tax return rows are retained independently of source transactions.
CREATE TABLE IF NOT EXISTS tax_return_row_snapshots (
    id              BIGINT         NOT NULL AUTO_INCREMENT,
    period_id       BIGINT         NOT NULL,
    display_order   INT            NOT NULL,
    description_key VARCHAR(200)   NOT NULL,
    line            VARCHAR(20)    NULL,
    amount          DECIMAL(19, 2) NULL,
    balance         DECIMAL(19, 2) NULL,
    total           BOOLEAN        NOT NULL,
    unmapped        BOOLEAN        NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tax_return_snapshot_period_order (period_id, display_order),
    CONSTRAINT fk_tax_return_snapshot_period FOREIGN KEY (period_id)
        REFERENCES tax_filing_periods (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tax_filing_settlements (
    id                BIGINT         NOT NULL AUTO_INCREMENT,
    company_id        BIGINT         NOT NULL,
    period_id         BIGINT         NOT NULL,
    type              VARCHAR(20)    NOT NULL,
    amount            DECIMAL(19, 2) NOT NULL,
    settlement_date   DATE           NOT NULL,
    bank_account_id   BIGINT         NULL,
    journal_id        BIGINT         NOT NULL,
    posted_by         VARCHAR(255)   NOT NULL,
    created_at        DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_tax_filing_settlements_company_period (company_id, period_id),
    CONSTRAINT fk_tax_filing_settlements_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_tax_filing_settlements_period FOREIGN KEY (period_id) REFERENCES tax_filing_periods (id),
    CONSTRAINT fk_tax_filing_settlements_bank FOREIGN KEY (bank_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_tax_filing_settlements_journal FOREIGN KEY (journal_id) REFERENCES general_journals (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 12. vendors -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS vendors (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    company_id      BIGINT       NOT NULL,
    name            VARCHAR(255) NOT NULL,
    email           VARCHAR(255) NOT NULL,
    business_name   VARCHAR(255) NOT NULL,
    address         VARCHAR(255) NOT NULL,
    city            VARCHAR(255) NOT NULL,
    province        VARCHAR(255) NOT NULL,
    postal_code     VARCHAR(255) NOT NULL,
    country         VARCHAR(255) NOT NULL,
    business_number VARCHAR(255) NULL,
    gst_number      VARCHAR(255) NULL,
    qst_number      VARCHAR(255) NULL,
    company_name    VARCHAR(255) NULL,
    title           VARCHAR(255) NULL,
    first_name      VARCHAR(255) NULL,
    middle_initial  VARCHAR(255) NULL,
    last_name       VARCHAR(255) NULL,
    job_title       VARCHAR(255) NULL,
    main_phone      VARCHAR(255) NULL,
    work_phone      VARCHAR(255) NULL,
    mobile_phone    VARCHAR(255) NULL,
    fax             VARCHAR(255) NULL,
    website         VARCHAR(255) NULL,
    secondary_email VARCHAR(255) NULL,
    cc_email        VARCHAR(255) NULL,
    ship_from_address VARCHAR(1000) NULL,
    account_number  VARCHAR(255) NULL,
    payment_terms   VARCHAR(255) NULL,
    billing_rate_level VARCHAR(255) NULL,
    print_on_cheque_as VARCHAR(255) NULL,
    credit_limit    DECIMAL(19, 2) NULL,
    tax_agency      BOOLEAN NOT NULL DEFAULT FALSE,
    tax_return_type VARCHAR(255) NULL,
    tax_reporting_period VARCHAR(255) NULL,
    tax_period_ending VARCHAR(255) NULL,
    tax_label       VARCHAR(255) NULL,
    sales_tax_registration_number VARCHAR(255) NULL,
    sales_tax_account_id BIGINT NULL,
    purchase_tax_account_id BIGINT NULL,
    track_sales_tax_separately BOOLEAN NOT NULL DEFAULT FALSE,
    track_purchase_tax_separately BOOLEAN NOT NULL DEFAULT FALSE,
    tax_on_other_taxes BOOLEAN NOT NULL DEFAULT FALSE,
    tax_included_on_expenses BOOLEAN NOT NULL DEFAULT FALSE,
    default_expense_account1_id BIGINT NULL,
    default_expense_account2_id BIGINT NULL,
    default_expense_account3_id BIGINT NULL,
    vendor_type     VARCHAR(255) NULL,
    custom_fields   VARCHAR(2000) NULL,
    inactive        BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      DATETIME(6)  NOT NULL,
    updated_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_vendors_company_email (company_id, email),
    KEY idx_vendors_company (company_id),
    CONSTRAINT fk_vendors_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_vendors_sales_tax_account FOREIGN KEY (sales_tax_account_id)
        REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_vendors_purchase_tax_account FOREIGN KEY (purchase_tax_account_id)
        REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_vendors_default_expense_account1 FOREIGN KEY (default_expense_account1_id)
        REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_vendors_default_expense_account2 FOREIGN KEY (default_expense_account2_id)
        REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_vendors_default_expense_account3 FOREIGN KEY (default_expense_account3_id)
        REFERENCES chart_of_accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 13. bills ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS bills (
    id           BIGINT         NOT NULL AUTO_INCREMENT,
    company_id   BIGINT         NOT NULL,
    bill_number  VARCHAR(255)   NOT NULL,
    vendor_document_reference VARCHAR(120) NULL,
    vendor_id    BIGINT         NOT NULL,
    bill_date    DATE           NOT NULL,
    due_date     DATE           NOT NULL,
    status       VARCHAR(32)    NOT NULL,
    tax_regime   VARCHAR(30)    NULL,
    subtotal     DECIMAL(19, 2) NOT NULL,
    gst_amount   DECIMAL(19, 2) NOT NULL,
    hst_amount   DECIMAL(19, 2) NOT NULL,
    qst_amount   DECIMAL(19, 2) NOT NULL,
    other_tax_amount DECIMAL(19, 2) NOT NULL DEFAULT 0,
    total_amount DECIMAL(19, 2) NOT NULL,
    paid_amount  DECIMAL(19, 2) NULL,
    credited_amount DECIMAL(19, 2) NOT NULL DEFAULT 0,
    notes        VARCHAR(1000)  NULL,
    cancellation_reason VARCHAR(1000) NULL,
    cancelled_at DATETIME(6)    NULL,
    created_at   DATETIME(6)    NOT NULL,
    updated_at   DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bills_company_number (company_id, bill_number),
    KEY idx_bills_company (company_id),
    KEY idx_bills_vendor (vendor_id),
    KEY idx_bills_status (status),
    KEY idx_bills_date (bill_date),
    CONSTRAINT fk_bills_vendor FOREIGN KEY (vendor_id) REFERENCES vendors (id),
    CONSTRAINT fk_bills_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 14. bill_line_items -----------------------------------------------------
CREATE TABLE IF NOT EXISTS bill_line_items (
    id                 BIGINT         NOT NULL AUTO_INCREMENT,
    bill_id            BIGINT         NOT NULL,
    expense_account_id BIGINT         NULL,
    description        VARCHAR(255)   NOT NULL,
    quantity           DECIMAL(19, 2) NOT NULL,
    unit_price         DECIMAL(19, 2) NOT NULL,
    total              DECIMAL(19, 2) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_bill_line_items_bill (bill_id),
    KEY idx_bill_line_items_account (expense_account_id),
    CONSTRAINT fk_bill_line_items_bill    FOREIGN KEY (bill_id)            REFERENCES bills             (id) ON DELETE CASCADE,
    CONSTRAINT fk_bill_line_items_account FOREIGN KEY (expense_account_id) REFERENCES chart_of_accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 15. bill_payments -------------------------------------------------------
CREATE TABLE IF NOT EXISTS bill_payments (
    id              BIGINT         NOT NULL AUTO_INCREMENT,
    company_id      BIGINT         NOT NULL,
    bill_id         BIGINT         NOT NULL,
    bank_account_id BIGINT         NULL,
    amount          DECIMAL(19, 2) NOT NULL,
    payment_date    DATE           NOT NULL,
    payment_method  VARCHAR(32)    NOT NULL,
    status          VARCHAR(32)    NOT NULL,
    transaction_id  VARCHAR(255)   NOT NULL,
    notes           VARCHAR(500)   NULL,
    created_at      DATETIME(6)    NOT NULL,
    updated_at      DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_bill_payments_company (company_id),
    KEY idx_bill_payments_bill (bill_id),
    KEY idx_bill_payments_bank_account (bank_account_id),
    KEY idx_bill_payments_status (status),
    KEY idx_bill_payments_date (payment_date),
    CONSTRAINT fk_bill_payments_bill         FOREIGN KEY (bill_id)         REFERENCES bills             (id),
    CONSTRAINT fk_bill_payments_bank_account FOREIGN KEY (bank_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_bill_payments_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 16. fiscal_years --------------------------------------------------------
CREATE TABLE IF NOT EXISTS fiscal_years (
    id                 BIGINT         NOT NULL AUTO_INCREMENT,
    company_id         BIGINT         NOT NULL,
    label              VARCHAR(255)   NOT NULL,
    start_date         DATE           NOT NULL,
    end_date           DATE           NOT NULL,
    status             VARCHAR(32)    NOT NULL,
    closing_journal_id BIGINT         NULL,
    closed_date        DATE           NULL,
    closed_by          VARCHAR(500)   NULL,
    net_income         DECIMAL(19, 2) NULL,
    created_at         DATETIME(6)    NOT NULL,
    updated_at         DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_fiscal_years_company_label (company_id, label),
    KEY idx_fiscal_years_company (company_id),
    KEY idx_fiscal_years_status (status),
    CONSTRAINT fk_fiscal_years_closing_journal FOREIGN KEY (closing_journal_id) REFERENCES general_journals (id),
    CONSTRAINT fk_fiscal_years_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS fiscal_year_audit_events (
    id                       BIGINT         NOT NULL AUTO_INCREMENT,
    company_id               BIGINT         NOT NULL,
    fiscal_year_id           BIGINT         NOT NULL,
    event_type               VARCHAR(20)    NOT NULL,
    event_date               DATE           NOT NULL,
    occurred_at              DATETIME(6)    NOT NULL,
    actor                    VARCHAR(500)   NOT NULL,
    fiscal_year_label        VARCHAR(255)   NOT NULL,
    fiscal_year_start_date   DATE           NOT NULL,
    fiscal_year_end_date     DATE           NOT NULL,
    net_income               DECIMAL(19, 2) NULL,
    journal_number           VARCHAR(255)   NULL,
    PRIMARY KEY (id),
    KEY idx_fiscal_year_audit_company (company_id),
    KEY idx_fiscal_year_audit_fiscal_year (fiscal_year_id, occurred_at),
    CONSTRAINT fk_fiscal_year_audit_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_fiscal_year_audit_year FOREIGN KEY (fiscal_year_id) REFERENCES fiscal_years (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 17. bank reconciliation -------------------------------------------------
-- Imported source rows are retained as company-owned records.  The unique
-- row hash prevents a statement row from being imported twice for an account.
CREATE TABLE IF NOT EXISTS bank_reconciliation_sessions (
    id                BIGINT         NOT NULL AUTO_INCREMENT,
    company_id        BIGINT         NOT NULL,
    bank_account_id   BIGINT         NOT NULL,
    statement_date    DATE           NOT NULL,
    opening_balance   DECIMAL(19, 2) NOT NULL,
    transaction_total DECIMAL(19, 2) NOT NULL,
    ending_balance    DECIMAL(19, 2) NOT NULL,
    register_balance  DECIMAL(19, 2) NULL,
    report_lines_captured BOOLEAN NOT NULL DEFAULT FALSE,
    status            VARCHAR(16)    NOT NULL DEFAULT 'COMPLETED',
    reopen_state_captured BOOLEAN NOT NULL DEFAULT FALSE,
    reopened_at       DATETIME(6)    NULL,
    reopened_by       VARCHAR(255)   NULL,
    reopen_reason     VARCHAR(500)   NULL,
    completed_at      DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_bank_reconciliation_sessions_company_account (company_id, bank_account_id),
    KEY idx_bank_reconciliation_sessions_statement_date (statement_date),
    CONSTRAINT fk_bank_reconciliation_sessions_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_bank_reconciliation_sessions_account FOREIGN KEY (bank_account_id) REFERENCES chart_of_accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS bank_reconciliation_report_lines (
    id               BIGINT         NOT NULL AUTO_INCREMENT,
    session_id       BIGINT         NOT NULL,
    journal_entry_id BIGINT         NOT NULL,
    transaction_type VARCHAR(32)    NOT NULL,
    transaction_date DATE           NOT NULL,
    document_number  VARCHAR(100)   NULL,
    name             VARCHAR(255)   NULL,
    description      VARCHAR(500)   NULL,
    amount           DECIMAL(19, 2) NOT NULL,
    statement_transaction_id BIGINT NULL,
    statement_transaction_date DATE NULL,
    statement_description VARCHAR(1000) NULL,
    statement_reference VARCHAR(500) NULL,
    statement_fit_id VARCHAR(255) NULL,
    statement_source_hash VARCHAR(64) NULL,
    statement_amount DECIMAL(19, 2) NULL,
    source_document_type VARCHAR(32) NULL,
    source_document_id BIGINT NULL,
    source_status_before VARCHAR(32) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bank_reconciliation_report_journal_entry (session_id, journal_entry_id),
    KEY idx_bank_reconciliation_report_session (session_id),
    CONSTRAINT fk_bank_reconciliation_report_session FOREIGN KEY (session_id)
        REFERENCES bank_reconciliation_sessions (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS bank_categorization_rules (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    company_id         BIGINT       NOT NULL,
    name               VARCHAR(120) NOT NULL,
    match_text         VARCHAR(255) NOT NULL,
    priority           INTEGER      NOT NULL,
    target_account_id  BIGINT       NOT NULL,
    active             BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at         DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_bank_categorization_rules_company_priority (company_id, priority, id),
    CONSTRAINT fk_bank_categorization_rules_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_bank_categorization_rules_account FOREIGN KEY (target_account_id) REFERENCES chart_of_accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS bank_transactions (
    id                        BIGINT         NOT NULL AUTO_INCREMENT,
    company_id                BIGINT         NOT NULL,
    bank_account_id           BIGINT         NOT NULL,
    transaction_date          DATE           NOT NULL,
    description               VARCHAR(1000)  NOT NULL,
    amount                    DECIMAL(19, 2) NOT NULL,
    reference                 VARCHAR(500)   NULL,
    fit_id                    VARCHAR(255)   NULL,
    source_hash               VARCHAR(64)    NOT NULL,
    source_row_hash           VARCHAR(64)    NOT NULL,
    suggested_category_id     BIGINT         NULL,
    categorization_rule_id    BIGINT         NULL,
    category_reviewed         BOOLEAN        NOT NULL DEFAULT FALSE,
    reconciled                BOOLEAN        NOT NULL DEFAULT FALSE,
    reconciliation_session_id BIGINT         NULL,
    matched_journal_entry_id  BIGINT         NULL,
    created_at                DATETIME(6)    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bank_transactions_company_account_row (company_id, bank_account_id, source_row_hash),
    KEY idx_bank_transactions_company_account_status (company_id, bank_account_id, reconciled),
    KEY idx_bank_transactions_source_hash (company_id, bank_account_id, source_hash),
    KEY idx_bank_transactions_session (reconciliation_session_id),
    KEY idx_bank_transactions_suggested_category (company_id, suggested_category_id),
    UNIQUE KEY uk_bank_transactions_matched_journal_entry (matched_journal_entry_id),
    CONSTRAINT fk_bank_transactions_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_bank_transactions_account FOREIGN KEY (bank_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_bank_transactions_suggested_category FOREIGN KEY (suggested_category_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_bank_transactions_categorization_rule FOREIGN KEY (categorization_rule_id) REFERENCES bank_categorization_rules (id),
    CONSTRAINT fk_bank_transactions_session FOREIGN KEY (reconciliation_session_id)
        REFERENCES bank_reconciliation_sessions (id),
    CONSTRAINT fk_bank_transactions_matched_entry FOREIGN KEY (matched_journal_entry_id)
        REFERENCES journal_entries (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =========================================================================
-- Schema Updates (Migrations)
-- =========================================================================

-- Add is_active column to tax tables if they don't exist (MySQL 8.0.19+)
-- Note: Using a stored procedure for idempotency on older MySQL versions if needed,
-- but for simplicity we provide the ALTER statements.

SET @dropdown_query = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tax_agencies' AND COLUMN_NAME = 'is_active') > 0,
    'SELECT 1',
    'ALTER TABLE tax_agencies ADD COLUMN is_active BIT(1) NOT NULL DEFAULT 1 AFTER account_number'
));
PREPARE stmt FROM @dropdown_query;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS migration_import_previews (
    token_hash         CHAR(64)    NOT NULL,
    requested_by       VARCHAR(255) NOT NULL,
    company_id         BIGINT      NOT NULL,
    expires_at_epoch   BIGINT      NOT NULL,
    encrypted_package  LONGBLOB    NOT NULL,
    PRIMARY KEY (token_hash),
    KEY idx_migration_previews_expiry (expires_at_epoch)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS purchase_orders (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    vendor_id BIGINT NOT NULL,
    order_number VARCHAR(100) NOT NULL,
    order_date DATE NOT NULL,
    tax_regime VARCHAR(30) NOT NULL,
    status VARCHAR(24) NOT NULL,
    subtotal DECIMAL(19,2) NOT NULL,
    total_tax DECIMAL(19,2) NOT NULL,
    total_amount DECIMAL(19,2) NOT NULL,
    notes VARCHAR(1000) NULL,
    cancelled_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_purchase_orders_company_number (company_id, order_number),
    KEY idx_purchase_orders_company_date (company_id, order_date),
    CONSTRAINT fk_purchase_orders_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_purchase_orders_vendor FOREIGN KEY (vendor_id) REFERENCES vendors (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS purchase_order_lines (
    id BIGINT NOT NULL AUTO_INCREMENT,
    purchase_order_id BIGINT NOT NULL,
    expense_account_id BIGINT NULL,
    line_number INTEGER NOT NULL,
    description VARCHAR(500) NOT NULL,
    quantity DECIMAL(19,2) NOT NULL,
    unit_price DECIMAL(19,2) NOT NULL,
    line_total DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_purchase_order_lines_order FOREIGN KEY (purchase_order_id)
        REFERENCES purchase_orders (id) ON DELETE CASCADE,
    CONSTRAINT fk_purchase_order_lines_account FOREIGN KEY (expense_account_id)
        REFERENCES chart_of_accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS purchase_order_tax_lines (
    id BIGINT NOT NULL AUTO_INCREMENT,
    purchase_order_line_id BIGINT NOT NULL,
    tax_item_id BIGINT NULL,
    tax_item_code VARCHAR(40) NOT NULL,
    tax_item_name VARCHAR(255) NOT NULL,
    tax_rate DECIMAL(7,5) NOT NULL,
    agency_code VARCHAR(40) NOT NULL,
    agency_name VARCHAR(255) NOT NULL,
    payable_account_number VARCHAR(40) NULL,
    itc_account_number VARCHAR(40) NULL,
    purchase_return_line VARCHAR(20) NULL,
    taxable_base DECIMAL(19,2) NOT NULL,
    tax_amount DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_purchase_order_tax_line_code (purchase_order_line_id, tax_item_code),
    CONSTRAINT fk_purchase_order_tax_lines_order_line FOREIGN KEY (purchase_order_line_id)
        REFERENCES purchase_order_lines (id) ON DELETE CASCADE,
    CONSTRAINT fk_purchase_order_tax_lines_tax_item FOREIGN KEY (tax_item_id) REFERENCES tax_items (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS purchase_order_receipts (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    purchase_order_id BIGINT NOT NULL,
    receipt_date DATE NOT NULL,
    reference VARCHAR(120) NULL,
    status VARCHAR(16) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_purchase_order_receipts_order (company_id, purchase_order_id),
    CONSTRAINT fk_purchase_order_receipts_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_purchase_order_receipts_order FOREIGN KEY (purchase_order_id) REFERENCES purchase_orders (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS purchase_order_receipt_lines (
    id BIGINT NOT NULL AUTO_INCREMENT,
    receipt_id BIGINT NOT NULL,
    purchase_order_line_id BIGINT NOT NULL,
    quantity DECIMAL(19,2) NOT NULL,
    received_amount DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_purchase_order_receipt_lines_receipt FOREIGN KEY (receipt_id)
        REFERENCES purchase_order_receipts (id) ON DELETE CASCADE,
    CONSTRAINT fk_purchase_order_receipt_lines_order_line FOREIGN KEY (purchase_order_line_id)
        REFERENCES purchase_order_lines (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS purchase_order_bill_allocations (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    purchase_order_id BIGINT NOT NULL,
    purchase_order_line_id BIGINT NOT NULL,
    bill_id BIGINT NOT NULL,
    bill_line_item_id BIGINT NOT NULL,
    quantity DECIMAL(19,2) NOT NULL,
    net_amount DECIMAL(19,2) NOT NULL,
    tax_amount DECIMAL(19,2) NOT NULL,
    total_amount DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_purchase_order_allocations_order (company_id, purchase_order_id),
    CONSTRAINT fk_purchase_order_allocations_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_purchase_order_allocations_order FOREIGN KEY (purchase_order_id) REFERENCES purchase_orders (id),
    CONSTRAINT fk_purchase_order_allocations_order_line FOREIGN KEY (purchase_order_line_id)
        REFERENCES purchase_order_lines (id),
    CONSTRAINT fk_purchase_order_allocations_bill FOREIGN KEY (bill_id) REFERENCES bills (id),
    CONSTRAINT fk_purchase_order_allocations_bill_line FOREIGN KEY (bill_line_item_id)
        REFERENCES bill_line_items (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS supplier_credit_notes (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    source_bill_id BIGINT NOT NULL,
    credit_number VARCHAR(100) NOT NULL,
    credit_date DATE NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    subtotal DECIMAL(19,2) NOT NULL,
    total_tax DECIMAL(19,2) NOT NULL,
    total_amount DECIMAL(19,2) NOT NULL,
    issued_at DATETIME(6) NULL,
    journal_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_supplier_credit_company_number UNIQUE (company_id, credit_number),
    CONSTRAINT fk_supplier_credit_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_supplier_credit_source_bill FOREIGN KEY (source_bill_id) REFERENCES bills (id),
    KEY idx_supplier_credit_source_bill (company_id, source_bill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS supplier_credit_lines (
    id BIGINT NOT NULL AUTO_INCREMENT,
    credit_note_id BIGINT NOT NULL,
    source_bill_line_id BIGINT NOT NULL,
    line_number INTEGER NOT NULL,
    description VARCHAR(500) NOT NULL,
    net_amount DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_supplier_credit_lines_note FOREIGN KEY (credit_note_id)
        REFERENCES supplier_credit_notes (id) ON DELETE CASCADE,
    CONSTRAINT fk_supplier_credit_lines_source FOREIGN KEY (source_bill_line_id)
        REFERENCES bill_line_items (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS supplier_credit_tax_lines (
    id BIGINT NOT NULL AUTO_INCREMENT,
    credit_note_id BIGINT NOT NULL,
    tax_item_id BIGINT NULL,
    tax_item_code VARCHAR(40) NOT NULL,
    tax_item_name VARCHAR(255) NOT NULL,
    tax_rate DECIMAL(7,5) NOT NULL,
    agency_code VARCHAR(40) NOT NULL,
    agency_name VARCHAR(255) NOT NULL,
    payable_account_number VARCHAR(40) NULL,
    itc_account_number VARCHAR(40) NULL,
    purchase_return_line VARCHAR(20) NULL,
    taxable_base DECIMAL(19,2) NOT NULL,
    tax_amount DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_supplier_credit_tax_code UNIQUE (credit_note_id, tax_item_code),
    CONSTRAINT fk_supplier_credit_tax_note FOREIGN KEY (credit_note_id)
        REFERENCES supplier_credit_notes (id) ON DELETE CASCADE,
    CONSTRAINT fk_supplier_credit_tax_item FOREIGN KEY (tax_item_id) REFERENCES tax_items (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS supplier_credit_allocations (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    credit_note_id BIGINT NOT NULL,
    target_bill_id BIGINT NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    allocation_date DATE NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_supplier_credit_alloc_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_supplier_credit_alloc_note FOREIGN KEY (credit_note_id)
        REFERENCES supplier_credit_notes (id),
    CONSTRAINT fk_supplier_credit_alloc_bill FOREIGN KEY (target_bill_id) REFERENCES bills (id),
    KEY idx_supplier_credit_alloc_bill (company_id, target_bill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS supplier_credit_refunds (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    credit_note_id BIGINT NOT NULL,
    bank_account_id BIGINT NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    refund_date DATE NOT NULL,
    reference VARCHAR(255) NULL,
    reason VARCHAR(1000) NOT NULL,
    journal_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_supplier_credit_refund_reference UNIQUE (company_id, reference),
    CONSTRAINT fk_supplier_credit_refund_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_supplier_credit_refund_note FOREIGN KEY (credit_note_id)
        REFERENCES supplier_credit_notes (id),
    CONSTRAINT fk_supplier_credit_refund_bank FOREIGN KEY (bank_account_id)
        REFERENCES chart_of_accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS sales_quotes (
    id BIGINT NOT NULL AUTO_INCREMENT, company_id BIGINT NOT NULL, customer_id BIGINT NOT NULL,
    quote_number VARCHAR(80) NOT NULL, quote_date DATE NOT NULL, valid_until DATE NOT NULL,
    payment_terms_days INT NOT NULL DEFAULT 30, status VARCHAR(20) NOT NULL, tax_regime VARCHAR(30) NULL,
    subtotal DECIMAL(19,2) NOT NULL DEFAULT 0, gst_amount DECIMAL(19,2) NOT NULL DEFAULT 0,
    hst_amount DECIMAL(19,2) NOT NULL DEFAULT 0, qst_amount DECIMAL(19,2) NOT NULL DEFAULT 0,
    other_tax_amount DECIMAL(19,2) NOT NULL DEFAULT 0, total_amount DECIMAL(19,2) NOT NULL DEFAULT 0,
    notes VARCHAR(1000) NULL, converted_invoice_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL, updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id), UNIQUE KEY uk_sales_quotes_company_number (company_id, quote_number),
    UNIQUE KEY uk_sales_quotes_converted_invoice (converted_invoice_id),
    KEY idx_sales_quotes_company_date (company_id, quote_date),
    CONSTRAINT fk_sales_quotes_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_sales_quotes_customer FOREIGN KEY (customer_id) REFERENCES customers (id),
    CONSTRAINT fk_sales_quotes_invoice FOREIGN KEY (converted_invoice_id) REFERENCES invoices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS sales_quote_lines (
    id BIGINT NOT NULL AUTO_INCREMENT, quote_id BIGINT NOT NULL, line_number INT NOT NULL,
    description VARCHAR(1000) NOT NULL, quantity DECIMAL(19,2) NOT NULL, unit_price DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (id), KEY idx_sales_quote_lines_quote (quote_id),
    CONSTRAINT fk_sales_quote_lines_quote FOREIGN KEY (quote_id) REFERENCES sales_quotes (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS sales_quote_tax_lines (
    id BIGINT NOT NULL AUTO_INCREMENT, quote_id BIGINT NOT NULL, tax_item_id BIGINT NULL,
    tax_item_code VARCHAR(40) NOT NULL, tax_item_name VARCHAR(255) NOT NULL, tax_rate DECIMAL(7,5) NOT NULL,
    agency_code VARCHAR(40) NOT NULL, agency_name VARCHAR(255) NOT NULL,
    payable_account_number VARCHAR(40) NULL, itc_account_number VARCHAR(40) NULL,
    sales_return_line VARCHAR(20) NULL, purchase_return_line VARCHAR(20) NULL,
    taxable_base DECIMAL(19,2) NOT NULL, tax_amount DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (id), UNIQUE KEY uk_sales_quote_tax_item (quote_id, tax_item_code),
    KEY idx_sales_quote_tax_lines_quote (quote_id),
    CONSTRAINT fk_sales_quote_tax_lines_quote FOREIGN KEY (quote_id) REFERENCES sales_quotes (id) ON DELETE CASCADE,
    CONSTRAINT fk_sales_quote_tax_lines_item FOREIGN KEY (tax_item_id) REFERENCES tax_items (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Chart-of-account attributes used by company-scoped bank reconciliation
-- were added after the original table definition.  Each update only adds a
-- missing nullable column, preserving existing charts and their data.
SET @account_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chart_of_accounts' AND COLUMN_NAME = 'category') > 0,
    'SELECT 1', 'ALTER TABLE chart_of_accounts ADD COLUMN category VARCHAR(40) NULL'));
PREPARE stmt FROM @account_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @account_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chart_of_accounts' AND COLUMN_NAME = 'bank_statement_account_id_hash') > 0,
    'SELECT 1', 'ALTER TABLE chart_of_accounts ADD COLUMN bank_statement_account_id_hash VARCHAR(64) NULL'));
PREPARE stmt FROM @account_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @account_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chart_of_accounts' AND COLUMN_NAME = 'parent_account_id') > 0,
    'SELECT 1', 'ALTER TABLE chart_of_accounts ADD COLUMN parent_account_id BIGINT NULL'));
PREPARE stmt FROM @account_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @account_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chart_of_accounts' AND COLUMN_NAME = 'currency') > 0,
    'SELECT 1', 'ALTER TABLE chart_of_accounts ADD COLUMN currency VARCHAR(255) NULL'));
PREPARE stmt FROM @account_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @account_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chart_of_accounts' AND COLUMN_NAME = 'opening_balance') > 0,
    'SELECT 1', 'ALTER TABLE chart_of_accounts ADD COLUMN opening_balance DECIMAL(19, 2) NULL'));
PREPARE stmt FROM @account_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @account_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chart_of_accounts' AND COLUMN_NAME = 'opening_balance_date') > 0,
    'SELECT 1', 'ALTER TABLE chart_of_accounts ADD COLUMN opening_balance_date DATE NULL'));
PREPARE stmt FROM @account_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Optional transaction roots introduced after the original schema.  These
-- definitions are idempotent and never replace existing data.
CREATE TABLE IF NOT EXISTS written_cheques (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    cheque_number VARCHAR(255) NOT NULL,
    vendor_document_reference VARCHAR(120) NULL,
    cheque_date DATE NOT NULL,
    vendor_id BIGINT NOT NULL,
    bank_account_id BIGINT NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    memo VARCHAR(500) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    voided_at DATETIME NULL,
    void_reason VARCHAR(500) NULL,
    reissue_of_id BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_written_cheques_company_number (company_id, cheque_number),
    KEY idx_written_cheques_company (company_id),
    CONSTRAINT fk_written_cheques_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_written_cheques_vendor FOREIGN KEY (vendor_id) REFERENCES vendors (id),
    CONSTRAINT fk_written_cheques_bank FOREIGN KEY (bank_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_written_cheques_reissue FOREIGN KEY (reissue_of_id) REFERENCES written_cheques (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET @cheque_status_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'written_cheques' AND COLUMN_NAME = 'status') > 0,
    'SELECT 1',
    'ALTER TABLE written_cheques ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT ''ISSUED'''));
PREPARE stmt FROM @cheque_status_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
ALTER TABLE written_cheques MODIFY COLUMN status VARCHAR(16) NOT NULL DEFAULT 'DRAFT';

SET @cheque_voided_at_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'written_cheques' AND COLUMN_NAME = 'voided_at') > 0,
    'SELECT 1', 'ALTER TABLE written_cheques ADD COLUMN voided_at DATETIME NULL'));
PREPARE stmt FROM @cheque_voided_at_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @cheque_void_reason_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'written_cheques' AND COLUMN_NAME = 'void_reason') > 0,
    'SELECT 1', 'ALTER TABLE written_cheques ADD COLUMN void_reason VARCHAR(500) NULL'));
PREPARE stmt FROM @cheque_void_reason_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @cheque_reissue_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'written_cheques' AND COLUMN_NAME = 'reissue_of_id') > 0,
    'SELECT 1', 'ALTER TABLE written_cheques ADD COLUMN reissue_of_id BIGINT NULL'));
PREPARE stmt FROM @cheque_reissue_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @cheque_reissue_fk_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'written_cheques' AND CONSTRAINT_NAME = 'fk_written_cheques_reissue') > 0,
    'SELECT 1',
    'ALTER TABLE written_cheques ADD CONSTRAINT fk_written_cheques_reissue FOREIGN KEY (reissue_of_id) REFERENCES written_cheques (id)'));
PREPARE stmt FROM @cheque_reissue_fk_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS cheque_expenses (
    id BIGINT NOT NULL AUTO_INCREMENT,
    cheque_id BIGINT NOT NULL,
    account_id BIGINT NOT NULL,
    customer_job_id BIGINT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    memo VARCHAR(500) NULL,
    tax VARCHAR(40) NULL,
    PRIMARY KEY (id),
    KEY idx_cheque_expenses_cheque (cheque_id),
    CONSTRAINT fk_cheque_expenses_cheque FOREIGN KEY (cheque_id) REFERENCES written_cheques (id) ON DELETE CASCADE,
    CONSTRAINT fk_cheque_expenses_account FOREIGN KEY (account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_cheque_expenses_customer FOREIGN KEY (customer_job_id) REFERENCES customers (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET @cheque_expense_tax_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'cheque_expenses' AND COLUMN_NAME = 'tax') > 0,
    'SELECT 1', 'ALTER TABLE cheque_expenses ADD COLUMN tax VARCHAR(40) NULL'));
PREPARE stmt FROM @cheque_expense_tax_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS credit_card_charges (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    vendor_id BIGINT NOT NULL,
    charge_date DATE NOT NULL,
    memo VARCHAR(1000) NULL,
    vendor_document_reference VARCHAR(120) NULL,
    expense_account_id BIGINT NOT NULL,
    card_account_id BIGINT NOT NULL,
    total_amount DECIMAL(19, 2) NOT NULL,
    net_amount DECIMAL(19, 2) NOT NULL,
    tax_amount DECIMAL(19, 2) NOT NULL,
    tax_regime VARCHAR(30) NOT NULL,
    journal_id BIGINT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    voided_at DATETIME NULL,
    void_reason VARCHAR(500) NULL,
    reissue_of_id BIGINT NULL,
    PRIMARY KEY (id),
    KEY idx_credit_card_charges_company (company_id),
    CONSTRAINT fk_credit_card_charges_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_credit_card_charges_vendor FOREIGN KEY (vendor_id) REFERENCES vendors (id),
    CONSTRAINT fk_credit_card_charges_expense FOREIGN KEY (expense_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_credit_card_charges_card FOREIGN KEY (card_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_credit_card_charges_journal FOREIGN KEY (journal_id) REFERENCES general_journals (id),
    CONSTRAINT fk_credit_card_charges_reissue FOREIGN KEY (reissue_of_id) REFERENCES credit_card_charges (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS card_liability_settlements (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    card_account_id BIGINT NOT NULL,
    bank_account_id BIGINT NOT NULL,
    settlement_date DATE NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    statement_reference VARCHAR(120) NOT NULL,
    journal_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_card_settlements_company_card_reference (company_id, card_account_id, statement_reference),
    UNIQUE KEY uk_card_settlements_journal (journal_id),
    KEY idx_card_settlements_company_date (company_id, settlement_date),
    CONSTRAINT fk_card_settlements_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_card_settlements_card FOREIGN KEY (card_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_card_settlements_bank FOREIGN KEY (bank_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_card_settlements_journal FOREIGN KEY (journal_id) REFERENCES general_journals (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tax_document_lines (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    invoice_id BIGINT NULL,
    bill_id BIGINT NULL,
    credit_note_id BIGINT NULL,
    credit_card_charge_id BIGINT NULL,
    cheque_expense_id BIGINT NULL,
    tax_item_id BIGINT NULL,
    tax_item_code VARCHAR(40) NOT NULL,
    tax_item_name VARCHAR(255) NOT NULL,
    tax_rate DECIMAL(7, 5) NOT NULL,
    agency_code VARCHAR(40) NOT NULL,
    agency_name VARCHAR(255) NOT NULL,
    payable_account_number VARCHAR(40) NULL,
    itc_account_number VARCHAR(40) NULL,
    sales_return_line VARCHAR(20) NULL,
    purchase_return_line VARCHAR(20) NULL,
    sales_tax BIT(1) NOT NULL,
    taxable_base DECIMAL(19, 2) NOT NULL,
    tax_amount DECIMAL(19, 2) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tax_document_invoice_item (invoice_id, tax_item_code),
    UNIQUE KEY uk_tax_document_bill_item (bill_id, tax_item_code),
    UNIQUE KEY uk_tax_document_credit_note_item (credit_note_id, tax_item_code),
    UNIQUE KEY uk_tax_document_card_charge_item (credit_card_charge_id, tax_item_code),
    UNIQUE KEY uk_tax_document_cheque_expense_item (cheque_expense_id, tax_item_code),
    KEY idx_tax_document_lines_company_agency (company_id, agency_code),
    CONSTRAINT fk_tax_document_lines_company FOREIGN KEY (company_id) REFERENCES companies (id) ON DELETE CASCADE,
    CONSTRAINT fk_tax_document_lines_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id) ON DELETE CASCADE,
    CONSTRAINT fk_tax_document_lines_bill FOREIGN KEY (bill_id) REFERENCES bills (id) ON DELETE CASCADE,
    CONSTRAINT fk_tax_document_lines_credit_note FOREIGN KEY (credit_note_id) REFERENCES credit_notes (id) ON DELETE CASCADE,
    CONSTRAINT fk_tax_document_lines_card_charge FOREIGN KEY (credit_card_charge_id) REFERENCES credit_card_charges (id) ON DELETE CASCADE,
    CONSTRAINT fk_tax_document_lines_cheque_expense FOREIGN KEY (cheque_expense_id) REFERENCES cheque_expenses (id) ON DELETE CASCADE,
    CONSTRAINT fk_tax_document_lines_tax_item FOREIGN KEY (tax_item_id) REFERENCES tax_items (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET @card_charge_status_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'credit_card_charges' AND COLUMN_NAME = 'status') > 0,
    'SELECT 1',
    'ALTER TABLE credit_card_charges ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT ''POSTED'''));
PREPARE stmt FROM @card_charge_status_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
ALTER TABLE credit_card_charges MODIFY COLUMN status VARCHAR(16) NOT NULL DEFAULT 'DRAFT';

SET @card_charge_voided_at_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'credit_card_charges' AND COLUMN_NAME = 'voided_at') > 0,
    'SELECT 1', 'ALTER TABLE credit_card_charges ADD COLUMN voided_at DATETIME NULL'));
PREPARE stmt FROM @card_charge_voided_at_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @card_charge_void_reason_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'credit_card_charges' AND COLUMN_NAME = 'void_reason') > 0,
    'SELECT 1', 'ALTER TABLE credit_card_charges ADD COLUMN void_reason VARCHAR(500) NULL'));
PREPARE stmt FROM @card_charge_void_reason_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @card_charge_reissue_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'credit_card_charges' AND COLUMN_NAME = 'reissue_of_id') > 0,
    'SELECT 1', 'ALTER TABLE credit_card_charges ADD COLUMN reissue_of_id BIGINT NULL'));
PREPARE stmt FROM @card_charge_reissue_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @card_charge_reissue_fk_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'credit_card_charges' AND CONSTRAINT_NAME = 'fk_credit_card_charges_reissue') > 0,
    'SELECT 1',
    'ALTER TABLE credit_card_charges ADD CONSTRAINT fk_credit_card_charges_reissue FOREIGN KEY (reissue_of_id) REFERENCES credit_card_charges (id)'));
PREPARE stmt FROM @card_charge_reissue_fk_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS transfers (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    from_account_id BIGINT NOT NULL,
    to_account_id BIGINT NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    transfer_date DATE NULL,
    notes VARCHAR(1000) NULL,
    journal_id BIGINT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    voided_at DATETIME NULL,
    void_reason VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_transfers_company (company_id),
    CONSTRAINT fk_transfers_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_transfers_from_account FOREIGN KEY (from_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_transfers_to_account FOREIGN KEY (to_account_id) REFERENCES chart_of_accounts (id),
    CONSTRAINT fk_transfers_journal FOREIGN KEY (journal_id) REFERENCES general_journals (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET @transfer_status_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'transfers' AND COLUMN_NAME = 'status') > 0,
    'SELECT 1',
    'ALTER TABLE transfers ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT ''POSTED'''));
PREPARE stmt FROM @transfer_status_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
ALTER TABLE transfers MODIFY COLUMN status VARCHAR(16) NOT NULL DEFAULT 'DRAFT';

SET @transfer_voided_at_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'transfers' AND COLUMN_NAME = 'voided_at') > 0,
    'SELECT 1', 'ALTER TABLE transfers ADD COLUMN voided_at DATETIME NULL'));
PREPARE stmt FROM @transfer_voided_at_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @transfer_void_reason_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'transfers' AND COLUMN_NAME = 'void_reason') > 0,
    'SELECT 1', 'ALTER TABLE transfers ADD COLUMN void_reason VARCHAR(500) NULL'));
PREPARE stmt FROM @transfer_void_reason_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS investment_institutions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    name VARCHAR(160) NOT NULL,
    account_number VARCHAR(80) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    address VARCHAR(1000) NULL,
    institution_type VARCHAR(24) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_investment_institutions_company_account (company_id, account_number),
    KEY idx_investment_institutions_company (company_id),
    CONSTRAINT fk_investment_institutions_company FOREIGN KEY (company_id) REFERENCES companies (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS investment_snapshots (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    institution_id BIGINT NOT NULL,
    snapshot_date DATE NOT NULL,
    snapshot_source VARCHAR(12) NOT NULL,
    source_filename VARCHAR(255) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_investment_snapshots_institution_date (company_id, institution_id, snapshot_date),
    KEY idx_investment_snapshots_company_date (company_id, snapshot_date),
    CONSTRAINT fk_investment_snapshots_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_investment_snapshots_institution FOREIGN KEY (institution_id)
        REFERENCES investment_institutions (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS investment_positions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    snapshot_id BIGINT NOT NULL,
    symbol VARCHAR(64) NOT NULL,
    description VARCHAR(255) NOT NULL,
    quantity DECIMAL(24,8) NOT NULL,
    average_unit_cost DECIMAL(24,8) NOT NULL,
    acquisition_value DECIMAL(19,2) NOT NULL,
    market_price DECIMAL(24,8) NOT NULL,
    day_change_amount DECIMAL(19,2) NULL,
    day_change_percent DECIMAL(10,5) NULL,
    market_value DECIMAL(19,2) NOT NULL,
    accrued_interest DECIMAL(19,2) NULL,
    unrealized_gain DECIMAL(19,2) NULL,
    unrealized_gain_percent DECIMAL(10,5) NULL,
    borrowing_value DECIMAL(19,2) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_investment_positions_snapshot_symbol (snapshot_id, symbol),
    KEY idx_investment_positions_snapshot (snapshot_id),
    CONSTRAINT fk_investment_positions_snapshot FOREIGN KEY (snapshot_id)
        REFERENCES investment_snapshots (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS investment_transfers (
    id BIGINT NOT NULL AUTO_INCREMENT,
    company_id BIGINT NOT NULL,
    from_institution_id BIGINT NOT NULL,
    to_institution_id BIGINT NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    transfer_date DATE NOT NULL,
    symbol VARCHAR(64) NULL,
    quantity DECIMAL(24,8) NULL,
    notes VARCHAR(1000) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_investment_transfers_company_date (company_id, transfer_date),
    CONSTRAINT fk_investment_transfers_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_investment_transfers_from FOREIGN KEY (from_institution_id)
        REFERENCES investment_institutions (id),
    CONSTRAINT fk_investment_transfers_to FOREIGN KEY (to_institution_id)
        REFERENCES investment_institutions (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Protected invoice and bill attachments. Metadata and file content are
-- deliberately separate so list operations never retrieve binary content.
CREATE TABLE IF NOT EXISTS document_attachments (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    company_id     BIGINT        NOT NULL,
    invoice_id     BIGINT        NULL,
    bill_id        BIGINT        NULL,
    filename       VARCHAR(255)  NOT NULL,
    content_type   VARCHAR(100)  NOT NULL,
    content_length BIGINT        NOT NULL,
    content_sha256 CHAR(64)      NULL,
    created_at     DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    KEY idx_document_attachments_company (company_id),
    KEY idx_document_attachments_invoice (invoice_id),
    KEY idx_document_attachments_bill (bill_id),
    CONSTRAINT chk_document_attachment_owner CHECK (
        (invoice_id IS NOT NULL AND bill_id IS NULL)
        OR (invoice_id IS NULL AND bill_id IS NOT NULL)
    ),
    CONSTRAINT fk_document_attachments_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_document_attachments_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id) ON DELETE CASCADE,
    CONSTRAINT fk_document_attachments_bill FOREIGN KEY (bill_id) REFERENCES bills (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS document_attachment_contents (
    attachment_id BIGINT    NOT NULL,
    content       LONGBLOB  NOT NULL,
    PRIMARY KEY (attachment_id),
    CONSTRAINT fk_document_attachment_contents_attachment FOREIGN KEY (attachment_id)
        REFERENCES document_attachments (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS document_audit_events (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    company_id     BIGINT        NOT NULL,
    event_type     VARCHAR(40)   NOT NULL,
    target_type    VARCHAR(32)   NOT NULL,
    target_id      BIGINT        NULL,
    invoice_id     BIGINT        NULL,
    bill_id        BIGINT        NULL,
    filename       VARCHAR(255)  NULL,
    content_type   VARCHAR(100)  NULL,
    content_length BIGINT        NULL,
    content_sha256 CHAR(64)      NULL,
    occurred_at    DATETIME(6)   NOT NULL,
    actor          VARCHAR(255)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_document_audit_company_time (company_id, occurred_at),
    KEY idx_document_audit_invoice_time (company_id, invoice_id, occurred_at),
    KEY idx_document_audit_bill_time (company_id, bill_id, occurred_at),
    CONSTRAINT fk_document_audit_company FOREIGN KEY (company_id)
        REFERENCES companies (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Existing installations are upgraded non-destructively.  Company columns
-- intentionally begin nullable; CompanyOwnershipMigration backfills them once
-- AuthBootstrap has established the bootstrap company, then makes them NOT NULL.
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'app_users' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE app_users ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'customers' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE customers ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'vendors' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE vendors ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chart_of_accounts' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE chart_of_accounts ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'invoices' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE invoices ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bills' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE bills ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE payments ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bill_payments' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE bill_payments ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'general_journals' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE general_journals ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'general_ledger' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE general_ledger ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tax_agencies' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE tax_agencies ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tax_items' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE tax_items ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tax_groups' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE tax_groups ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tax_codes' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE tax_codes ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tax_filing_periods' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE tax_filing_periods ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fiscal_years' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE fiscal_years ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'written_cheques' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE written_cheques ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'credit_card_charges' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE credit_card_charges ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'transfers' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE transfers ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @company_column_sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bank_transactions' AND COLUMN_NAME = 'company_id') > 0,
    'SELECT 1', 'ALTER TABLE bank_transactions ADD COLUMN company_id BIGINT NULL'));
PREPARE stmt FROM @company_column_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @dropdown_query = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tax_items' AND COLUMN_NAME = 'is_active') > 0,
    'SELECT 1',
    'ALTER TABLE tax_items ADD COLUMN is_active BIT(1) NOT NULL DEFAULT 1 AFTER for_purchases'
));
PREPARE stmt FROM @dropdown_query;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dropdown_query = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tax_groups' AND COLUMN_NAME = 'is_active') > 0,
    'SELECT 1',
    'ALTER TABLE tax_groups ADD COLUMN is_active BIT(1) NOT NULL DEFAULT 1 AFTER name'
));
PREPARE stmt FROM @dropdown_query;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dropdown_query = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tax_codes' AND COLUMN_NAME = 'is_active') > 0,
    'SELECT 1',
    'ALTER TABLE tax_codes ADD COLUMN is_active BIT(1) NOT NULL DEFAULT 1 AFTER purchase_tax_group_id'
));
PREPARE stmt FROM @dropdown_query;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
