# REST API Reference

This document lists the REST routes currently exposed by the application's
controllers. It is an endpoint index, not a replacement for request DTO
validation or business rules in the services.

The application uses Java 25, Spring Boot 4.1.1, Spring Framework 7.0.9,
Spring Data JPA, and Hibernate. MySQL and SQLite are the supported database
engines; configure them through the first-run setup flow. H2 and PostgreSQL
configuration examples from older revisions no longer apply.

API requests use the application's security and company-scoping rules. The
required authentication and roles depend on the endpoint. Database setup,
browser pages, and schema administration are web flows rather than REST API
routes. See [`ARCHITECTURE.md`](../ARCHITECTURE.md) for the application and
security model.

## Billing and sales

### Customers — `/api/customers`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/customers` | Create a customer |
| GET | `/api/customers` | List customers |
| GET | `/api/customers/{id}` | Get a customer |
| GET | `/api/customers/email/{email}` | Find by email |
| GET | `/api/customers/gst/{gstNumber}` | Find by GST number |
| PUT | `/api/customers/{id}` | Update a customer |
| DELETE | `/api/customers/{id}` | Delete a customer |

### Invoices — `/api/invoices`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/invoices` | Create an invoice |
| GET | `/api/invoices` | List invoices |
| GET | `/api/invoices/{id}` | Get an invoice |
| GET | `/api/invoices/number/{invoiceNumber}` | Find by invoice number |
| GET | `/api/invoices/customer/{customerId}` | List a customer's invoices |
| GET | `/api/invoices/status/{status}` | Filter by status |
| GET | `/api/invoices/date-range` | Filter by date range |
| GET | `/api/invoices/overdue` | List overdue invoices |
| PUT | `/api/invoices/{id}` | Update an invoice |
| PUT | `/api/invoices/{id}/send` | Mark as sent |
| PUT | `/api/invoices/{id}/view` | Mark as viewed |
| PUT | `/api/invoices/{id}/cancel` | Cancel an invoice |
| DELETE | `/api/invoices/{id}` | Delete an invoice |

### Payments — `/api/payments`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/payments` | Record a payment |
| GET | `/api/payments` | List payments |
| GET | `/api/payments/{id}` | Get a payment |
| GET | `/api/payments/transaction/{transactionId}` | Find by transaction ID |
| GET | `/api/payments/invoice/{invoiceId}` | List payments for an invoice |
| GET | `/api/payments/status/{status}` | Filter by status |
| GET | `/api/payments/date-range` | Filter by date range |
| PUT | `/api/payments/{id}/complete` | Complete a payment |
| PUT | `/api/payments/{id}/refund` | Refund a payment |
| DELETE | `/api/payments/{id}` | Cancel a payment, retain its record, and reverse its posted journal |

### Vendors — `/api/vendors`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/vendors` | Create a vendor |
| GET | `/api/vendors` | List vendors |
| GET | `/api/vendors/{id}` | Get a vendor |
| GET | `/api/vendors/email/{email}` | Find by email |
| PUT | `/api/vendors/{id}` | Update a vendor |
| DELETE | `/api/vendors/{id}` | Delete a vendor |

### Bills — `/api/bills`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/bills` | Create a bill |
| GET | `/api/bills` | List bills |
| GET | `/api/bills/{id}` | Get a bill |
| GET | `/api/bills/vendor/{vendorId}` | List a vendor's bills |
| GET | `/api/bills/status/{status}` | Filter by status |
| GET | `/api/bills/date-range` | Filter by date range |
| GET | `/api/bills/overdue` | List overdue bills |
| PUT | `/api/bills/{id}` | Update a bill |
| PUT | `/api/bills/{id}/receive` | Mark a bill as received |
| PUT | `/api/bills/{id}/cancel` | Cancel a bill |
| DELETE | `/api/bills/{id}` | Delete a bill |

### Bill payments — `/api/bill-payments`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/bill-payments` | Record a bill payment |
| GET | `/api/bill-payments` | List bill payments |
| GET | `/api/bill-payments/{id}` | Get a bill payment |
| GET | `/api/bill-payments/bill/{billId}` | List payments for a bill |
| PUT | `/api/bill-payments/{id}/complete` | Complete a bill payment |
| PUT | `/api/bill-payments/{id}/refund` | Refund a bill payment |
| DELETE | `/api/bill-payments/{id}` | Delete a bill payment |

Supplier bills accept successive partial payments. Each new payment is checked
against the locked bill's remaining balance and an overpayment is rejected
before a payment or journal is written. Refund and void operations reverse the
payment journal and reduce the bill's paid total. Both customer and supplier
payments require an active CAD bank account; a missing or invalid account is
rejected rather than changing a subledger without a corresponding journal.

### Supplier credits — `/api/supplier-credits`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/supplier-credits` | List supplier credits for the selected company |
| POST | `/api/supplier-credits` | Issue a source-bill-linked credit with descriptive lines and saved tax reversal |
| GET | `/api/supplier-credits/{id}/available` | Get credit remaining after allocations and refunds |
| POST | `/api/supplier-credits/{id}/allocations` | Allocate credit to an active bill for the same vendor |
| POST | `/api/supplier-credits/{id}/refunds` | Record and post a cash refund against a bank account |

Credit requests contain `sourceBillId`, `creditNumber`, ISO `creditDate`,
`reason`, and `lines`; each line contains `sourceBillLineId`, `description`,
and `netAmount`. Allocations contain `targetBillId`, `amount`, and `date`.
Refunds contain `amount`, `date`, `bankAccountId`, `reference`, and `reason`.
The source bill is locked during issuance. Credits are limited to its remaining
uncredited value. Allocation is non-posting because issuance already debited
AP; refund journals debit bank and credit AP. The credit note and refund dates,
references, source bill, allocation target, and posted journals remain traceable.

### Purchase document references and card settlements

Bills, card charges, and cheques accept an optional `vendorDocumentReference`.
It is normalized for whitespace/case and checked within the current company and
vendor across those document types. Amount/date-only matching is deliberately
not used as a hard duplicate block. Voided/cancelled documents are ignored so a
corrected reissue can reuse the supplier reference.

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/card-liability-settlements` | Settle an outstanding card liability from a bank account |

The settlement request contains `cardAccountId`, `bankAccountId`,
`settlementDate`, `amount`, and `statementReference`. It posts only a debit to
the card liability and a credit to bank; it does not record another expense.
The reference is unique per company/card account and the amount cannot exceed
the posted outstanding liability.

### Purchase orders — `/api/purchase-orders`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/purchase-orders` | Create a company-scoped draft order with saved tax snapshots |
| GET | `/api/purchase-orders` | List orders for the selected company |
| GET | `/api/purchase-orders/{id}` | Get an order and its lines |
| POST | `/api/purchase-orders/{id}/approve` | Accept an order |
| POST | `/api/purchase-orders/{id}/cancel` | Cancel an order before receiving or billing |
| POST | `/api/purchase-orders/{id}/receipts` | Record a partial or complete receipt |
| POST | `/api/purchase-orders/{id}/receipts/{receiptId}/cancel` | Cancel a receipt not required by an existing bill allocation |
| POST | `/api/purchase-orders/{id}/bill-allocations` | Match draft bill lines to received order quantities |

Receipt requests identify order lines and quantities. Bill-allocation requests
identify the bill, its lines, and the matched order-line quantities. A bill
must belong to the order's vendor, its lines must match ordered prices and
quantities, and its matched quantity cannot exceed received quantity. Multiple
receipts and bills are supported; cumulative received and invoiced quantities
and gross amounts are capped at the accepted order. Orders, receipts, and
matching records do not post journals. Posting starts when the matched supplier
bill is received; the bill keeps the purchase-order tax snapshots used for
accounting. Cancelling an order with active receipts or allocations is blocked.

### Billing reports — `/api/reports`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/reports/revenue` | Revenue report |
| GET | `/api/reports/aging?asOf=YYYY-MM-DD` | Receivables aging as of a date |
| GET | `/api/reports/invoice-status-summary` | Invoice status totals |
| GET | `/api/reports/tax-summary` | Billing tax summary |

Revenue and tax-summary requests require `startDate` and `endDate` in ISO date
format, with the start on or before the end. Billing reports include issued
invoices only; the sales-tax summary includes configured taxes outside GST,
HST, and QST. These internal reports are not substitutes for a filed tax return.

### Payables aging — `/api/purchase-reports`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/purchase-reports/vendor-aging?asOf=YYYY-MM-DD` | Payables aging as of a date |

## Accounting

### Chart of accounts — `/api/chart-of-accounts`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/chart-of-accounts` | Create an account |
| GET | `/api/chart-of-accounts` | List accounts |
| GET | `/api/chart-of-accounts/active` | List active accounts |
| GET | `/api/chart-of-accounts/{id}` | Get an account |
| GET | `/api/chart-of-accounts/number/{accountNumber}` | Find by account number |
| GET | `/api/chart-of-accounts/type/{type}` | Filter by account type |
| PUT | `/api/chart-of-accounts/{id}` | Update an account |
| DELETE | `/api/chart-of-accounts/{id}` | Deactivate an account without removing its accounting history |

### Journals — `/api/journals`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/journals` | Create a journal |
| GET | `/api/journals` | List journals |
| GET | `/api/journals/{id}` | Get a journal |
| GET | `/api/journals/number/{journalNumber}` | Find by journal number |
| GET | `/api/journals/status/{status}` | Filter by status |
| GET | `/api/journals/date-range` | Filter by date range |
| GET | `/api/journals/posted/date-range` | List posted journals by date |
| PUT | `/api/journals/{id}` | Update a journal |
| PUT | `/api/journals/{id}/post` | Post a journal |
| PUT | `/api/journals/{id}/reverse` | Reverse a journal |
| DELETE | `/api/journals/{id}` | Delete a journal |

Journal endpoints use a DTO that exposes journal-line identifiers and account
names without serializing JPA entity relationships. `POST /api/journals` accepts
the narrative, date, reference and entry values; client-supplied journal IDs,
journal numbers, statuses and posting actors are ignored. New journals always
start as `DRAFT`. Posting and reversal record the authenticated principal, not a
caller-supplied actor. Generic reversal is limited to directly entered journals;
source-linked journals must use the corresponding invoice, payment, transfer,
credit, tax or other source workflow.

### General ledger — `/api/general-ledger`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/general-ledger` | List ledger balances |
| GET | `/api/general-ledger/account/{accountId}` | Get a ledger balance by account |

### Accounting reports — `/api/accounting-reports`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/accounting-reports/trial-balance` | Trial balance |
| GET | `/api/accounting-reports/balance-sheet` | Balance sheet |
| GET | `/api/accounting-reports/income-statement` | Income statement |
| GET | `/api/accounting-reports/account-detail/{accountId}` | Account detail |
| GET | `/api/accounting-reports/account-transactions/{accountId}` | Account transactions |
| GET | `/api/accounting-reports/account-type-balances` | Balances by account type |

### Fiscal years — `/api/fiscal-years`

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/fiscal-years` | Create a fiscal year |
| GET | `/api/fiscal-years` | List fiscal years |
| GET | `/api/fiscal-years/{id}` | Get a fiscal year |
| GET | `/api/fiscal-years/{id}/history` | Get close/reopen audit events |
| PUT | `/api/fiscal-years/{id}/close` | Close a fiscal year |
| PUT | `/api/fiscal-years/{id}/reopen` | Reopen a fiscal year |
| DELETE | `/api/fiscal-years/{id}` | Delete an open fiscal year |

Fiscal-year creation accepts only `label`, `startDate`, and `endDate`; the
server assigns the company, identifier, and `OPEN` status. Responses use
cycle-safe DTOs. Closing and reopening are restricted to company administrators
and accountants and record the authenticated actor in the fiscal-year audit
history. Financial reports remain internal, ledger-derived reports; they are
not agency submissions or corporate T2 returns.

## Tax

### Tax agencies — `/api/tax-agencies`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/tax-agencies` | List agencies |
| GET | `/api/tax-agencies/{id}` | Get an agency |
| POST | `/api/tax-agencies` | Create an agency |
| PUT | `/api/tax-agencies/{id}` | Update an agency |
| DELETE | `/api/tax-agencies/{id}` | Delete an agency |
| GET | `/api/tax-agencies/{id}/report` | Get an agency report |

### Tax codes — `/api/tax-codes`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/tax-codes` | List tax codes |
| GET | `/api/tax-codes/{id}` | Get a tax code |
| POST | `/api/tax-codes` | Create a tax code |
| PUT | `/api/tax-codes/{id}` | Update a tax code |
| DELETE | `/api/tax-codes/{id}` | Delete a tax code |

### Tax filings — `/api/tax-filings`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/tax-filings` | List filings |
| GET | `/api/tax-filings/{id}` | Get a filing |
| POST | `/api/tax-filings` | Create a filing |
| POST | `/api/tax-filings/{id}/calculate` | Calculate a filing |
| POST | `/api/tax-filings/{id}/file` | Mark a filing as filed |
| POST | `/api/tax-filings/{id}/pay` | Record filing payment |
| POST | `/api/tax-filings/{id}/cancel` | Cancel a filing |

### Tax impact — `/api/tax/impact`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/tax/impact/agency/{id}` | Get agency tax impact |
| GET | `/api/tax/impact/item/{id}` | Get item tax impact |
| GET | `/api/tax/impact/group/{id}` | Get group tax impact |
| GET | `/api/tax/impact/code/{id}` | Get code tax impact |

### Tax reports — `/api/tax`

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/tax/reconciliation` | Tax reconciliation report |
| GET | `/api/tax/agencies` | Agency report data |
| GET | `/api/tax/codes` | Tax-code report data |
| GET | `/api/tax/periods` | Filing-period report data |
| GET | `/api/tax/periods/{id}` | Filing-period detail |

## Request and response models

The request and response shapes are defined by the relevant controller and any
DTO or entity it uses, with write rules enforced by controller/service
validation. Consult those classes when integrating a route; do not infer
writable fields from database columns alone.

Date-range routes accept `startDate` and `endDate` query parameters where
implemented. See the individual controller method for exact parameter
requirements and validation.

For browser workflows, database setup, attachments, backup/restore, and schema
administration, see [`README.md`](README.md) and
[`ARCHITECTURE.md`](../ARCHITECTURE.md).
