# General Journal User Guide

This guide covers journal workflows and examples. For the full current REST
endpoint inventory, see [`API_DOCUMENTATION.md`](API_DOCUMENTATION.md).

## Overview

The General Journal system adds a complete double-entry accounting layer to your billing system. It enables you to:

- Create and post journal entries with automatic debit/credit balancing
- Maintain a General Ledger with running account balances
- Generate financial statements (Trial Balance, Balance Sheet, Income Statement)
- Track all accounting transactions with full audit trail
- Support journal reversals for correcting past entries

## Key Concepts

### Chart of Accounts (COA)
A master list of all accounts your company uses for recording transactions.

**Account Types:**
- **ASSET** (1000-1999) - Cash, Accounts Receivable, Equipment
- **LIABILITY** (2000-2999) - Accounts Payable, GST Payable, Notes Payable
- **EQUITY** (3000-3999) - Owner's Capital, Retained Earnings
- **REVENUE** (4000-4999) - Sales, Service Revenue
- **EXPENSE** (5000-5999) - Rent, Salaries, Utilities
- **CONTRA_ASSET** - Allowance for Doubtful Accounts
- **CONTRA_LIABILITY** - Discounts on Bonds Payable

### General Journal
The main journal for recording all accounting transactions.

**Journal Statuses:**
- **DRAFT** - Journal is being prepared and can be edited or deleted.
- **POSTED** - Journal affects the general ledger. Editing posted journals is
  controlled by the company's posted-journal editing setting, but system
  journals linked to source documents and journals with reconciled lines cannot
  be edited directly. Reverse and repost instead to preserve document and bank
  statement history.
- **REVERSED** - The posted journal has been reversed; the system also creates
  and posts an offsetting journal.
- **CANCELLED** - A retained status value; the REST API does not expose a
  journal-cancellation action.

### Journal Entries
Individual debit/credit lines within a journal.

**Requirements:**
- Each journal must contain at least two lines and balance (Total Debits = Total Credits).
- Each line must have either a positive debit or a positive credit, never both, and amounts are limited to two decimal places.
- Each line must reference an active account from the same company.
- New journals always start as `DRAFT`; callers cannot set the status or journal number through the REST API.
- Manual journal tax lines retain the tax rate, agency, account mapping, eligibility and return-line mapping used when the journal is created. Reversals copy those tax snapshots.
- Generic reversal is limited to directly entered journals. Reverse source-linked invoices, credits, payments, transfers, card activity and tax filings through their source workflow.

### General Ledger
Maintains posted journal activity for each account. The web ledger, dashboard account balances, and Chart of Accounts use the same natural-side ending balance: the applicable opening balance plus posted journal activity after its opening-balance date. The opening balance is a starting baseline and does not itself post a journal; debit and credit totals remain totals of posted journal entries. Opening balances must be represented by a balanced opening journal when they are to form part of the accounting ledger and trial balance.

Bank reconciliation is tracked separately for each journal line and does not replace the journal's `POSTED` status: posting records the entry in the ledger, while clearing confirms a bank-account line against a bank statement. The journal list and detail show an aggregate reconciliation indicator beside the posted status (`Cleared`, `Partially cleared`, or `Not cleared`) when the journal contains bank-account lines; the detail also shows the state of each bank-account line. In the journal list, status indicators are borderless icons with accessible labels, and the inline checkboxes show journals matching any selected journal or reconciliation status. `All` and `None` checkboxes select or clear every status at once. Date filtering is also available; custom date inputs appear only for the custom-range preset. The list's posted column displays the posting date without its time.

## API Endpoints

### Chart of Accounts Management

#### Create Account
```
POST /api/chart-of-accounts
Content-Type: application/json

{
  "accountNumber": "1010",
  "accountName": "Cash",
  "accountType": "ASSET",
  "description": "Company operating bank account",
  "isActive": true
}
```

#### Get All Accounts
```
GET /api/chart-of-accounts
```

#### Get Active Accounts
```
GET /api/chart-of-accounts/active
```

#### Get Account by ID
```
GET /api/chart-of-accounts/{id}
```

#### Get Account by Number
```
GET /api/chart-of-accounts/number/{accountNumber}
```

#### Get Accounts by Type
```
GET /api/chart-of-accounts/type/{type}

Type values: ASSET, LIABILITY, EQUITY, REVENUE, EXPENSE, CONTRA_ASSET, CONTRA_LIABILITY
```

#### Update Account
```
PUT /api/chart-of-accounts/{id}
Content-Type: application/json
```

#### Delete Account
```
DELETE /api/chart-of-accounts/{id}
```

This operation deactivates the account instead of physically deleting it, so
existing journals and reports retain their account history. Inactive accounts
remain available to historical reports but are omitted from active-account
selection.

### General Journal Management

#### Create Journal (Draft)
```
POST /api/journals
Content-Type: application/json

{
  "journalDate": "2024-05-24",
  "narrative": "Record sales transaction for Invoice INV-001",
  "reference": "INV-001",
  "entries": [
    {
      "accountId": 1,
      "debit": 1000.00,
      "credit": 0.00,
      "description": "Accounts Receivable - Customer A",
      "lineNumber": 1
    },
    {
      "accountId": 4,
      "debit": 0.00,
      "credit": 1000.00,
      "description": "Sales Revenue",
      "lineNumber": 2
    }
  ]
}
```

#### Get All Journals
```
GET /api/journals
```

#### Get Journal by ID
```
GET /api/journals/{id}
```

#### Get Journal by Number
```
GET /api/journals/number/{journalNumber}
```

#### Get Journals by Status
```
GET /api/journals/status/{status}

Status values: DRAFT, POSTED, REVERSED, CANCELLED
```

#### Get Journals by Date Range
```
GET /api/journals/date-range?startDate=2024-05-01&endDate=2024-05-31
```

#### Get Posted Journals by Date Range
```
GET /api/journals/posted/date-range?startDate=2024-05-01&endDate=2024-05-31
```

#### Update Journal (Draft Only)
```
PUT /api/journals/{id}
Content-Type: application/json
```

#### Post Journal
Finalizes the journal and updates the General Ledger.

```
PUT /api/journals/{id}/post
```

Response:
```json
{
  "id": 1,
  "journalNumber": "JL-ABC12345",
  "status": "POSTED",
  "postedDate": "2024-05-24T10:30:00",
  "postedBy": "authenticated-user"
}
```

#### Reverse Journal
Creates an offsetting journal entry to reverse a posted journal.

```
PUT /api/journals/{id}/reverse?reason=Incorrect%20account%20coding
```

Posting and reversal record the authenticated principal; the actor cannot be
chosen by a request parameter. Reversal is rejected for source-linked journals
so their originating document and related reports remain synchronized.

#### Delete Journal (Draft Only)
```
DELETE /api/journals/{id}
```

### General Ledger

#### Get All Ledger Accounts
```
GET /api/general-ledger
```

Returns running balances for all accounts.

#### Get Ledger by Account ID
```
GET /api/general-ledger/account/{accountId}
```

Response:
```json
{
  "id": 1,
  "account": {
    "id": 1,
    "accountNumber": "1010",
    "accountName": "Cash"
  },
  "debitBalance": 5000.00,
  "creditBalance": 1000.00,
  "balance": 4000.00,
  "lastUpdated": "2024-05-24T10:30:00"
}
```

### Financial Reports

#### Trial Balance
```
GET /api/accounting-reports/trial-balance
GET /api/accounting-reports/trial-balance?asOf=2026-03-31&beforeClose=true
```

`asOf` is optional (defaults to today); `beforeClose=true` returns the
pre-closing view. The default includes posted closing journals.

Response:
```json
{
  "accounts": {
    "1010": {
      "accountNumber": "1010",
      "accountName": "Cash",
      "debitBalance": 5000.00,
      "creditBalance": 1000.00,
      "balance": 4000.00
    },
    "1200": {
      "accountNumber": "1200",
      "accountName": "Accounts Receivable",
      "debitBalance": 2000.00,
      "creditBalance": 0.00,
      "balance": 2000.00
    }
  },
  "totalDebits": 7000.00,
  "totalCredits": 7000.00,
  "balanced": true
}
```

#### Balance Sheet
```
GET /api/accounting-reports/balance-sheet
GET /api/accounting-reports/balance-sheet?asOf=2026-03-31
```

`asOf` is optional (defaults to today).

Response:
```json
{
  "totalAssets": 10000.00,
  "totalLiabilities": 3000.00,
  "totalEquity": 7000.00,
  "balanced": true,
  "totalLiabilitiesAndEquity": 10000.00
}
```

#### Income Statement
```
GET /api/accounting-reports/income-statement
GET /api/accounting-reports/income-statement?startDate=2026-01-01&endDate=2026-03-31
```

`startDate` and `endDate` select the income period; omitted dates default to
year-to-date through `asOf` (or today). Closing journals are excluded so
closed periods retain their original revenue, expenses, and profit.

Response:
```json
{
  "totalRevenue": 15000.00,
  "totalExpenses": 5000.00,
  "netIncome": 10000.00
}
```

The consolidated web report is available at `/reports/accounting`. It supports
an as-of date for the balance sheet and both trial balances, plus a separate
start/end period for the income statement. The income-period end cannot be
after the report's as-of date, and its start cannot be after its end. Its after-closing trial balance and
balance sheet include posted fiscal-year closing journals; the before-closing
trial balance removes those closing journals and their reversals. Period income
statements likewise exclude closing journals so a closed period continues to
show its revenue, expenses, and profit. PDF and CSV downloads use the selected
dates and the authenticated company's data. When omitted, the income period
defaults to the company's configured fiscal-year start through the report date.
Dated trial balances and balance sheets use configured opening balances as of
the report date and exclude journal activity on or before each account's opening
balance date. The legacy `/accounting/trial-balance` web path redirects to this
consolidated report.

#### Account Type Balances
```
GET /api/accounting-reports/account-type-balances
```

Response:
```json
{
  "ASSET": 10000.00,
  "LIABILITY": 3000.00,
  "EQUITY": 7000.00,
  "REVENUE": 15000.00,
  "EXPENSE": 5000.00
}
```

#### Account Detail
```
GET /api/accounting-reports/account-detail/{accountId}
```

#### Account Transactions
```
GET /api/accounting-reports/account-transactions/{accountId}
```

## Integration with Billing System

### Journal Entries from Billing Workflows

Supported invoice, bill, and payment posting workflows create and post journal
entries. Typical invoice entries include:

#### When Invoice is Created
```
Debit: Accounts Receivable
Credit: Sales Revenue
Credit: GST/HST/QST Payable, when applicable
```

#### When Payment is Received
```
Entry: Debit Cash, Credit Accounts Receivable
```

#### Example: Setup Auto-Journal from Invoice

1. **Create Chart of Accounts:**
   - 1200 Accounts Receivable (ASSET)
   - 2300 GST Payable (LIABILITY)
   - 4010 Sales Revenue (REVENUE)

2. **When Invoice Created:**
   ```
   POST /api/journals
   {
     "narrative": "Invoice created",
     "reference": "INV-001",
     "entries": [
       {"accountId": 3, "debit": 1656.50, "credit": 0},
       {"accountId": 4, "debit": 0, "credit": 1570.00},
       {"accountId": 2, "debit": 0, "credit": 86.50}
     ]
   }
   ```

3. **Then Post It:**
   ```
   PUT /api/journals/{id}/post
   ```

## Typical Chart of Accounts Setup (Canadian Company)

### ASSETS (1000-1999)
- 1010 Cash
- 1020 Petty Cash
- 1100 Accounts Receivable
- 1150 Allowance for Doubtful Accounts (Contra-Asset)
- 1200 Short-term Investments
- 1500 Equipment
- 1550 Accumulated Depreciation - Equipment (Contra-Asset)

### LIABILITIES (2000-2999)
- 2100 Accounts Payable
- 2200 GST Payable
- 2210 HST Payable
- 2300 PST Payable
- 2400 Accrued Expenses
- 2500 Short-term Loans

### EQUITY (3000-3999)
- 3100 Owner's Capital
- 3200 Retained Earnings
- 3300 Current Period Earnings

### REVENUE (4000-4999)
- 4010 Sales Revenue
- 4100 Service Revenue
- 4200 Interest Income

### EXPENSES (5000-5999)
- 5010 Salaries and Wages
- 5020 Rent Expense
- 5030 Utilities Expense
- 5040 Office Supplies
- 5050 Depreciation Expense
- 5060 Professional Fees
- 5070 Marketing Expense

## Workflow Example

### Step 1: Setup Chart of Accounts
```bash
# Create accounts
POST /api/chart-of-accounts (Cash, AR, Revenue, etc.)
```

### Step 2: Create Journal Entry (Draft)
```bash
# Create new journal in draft status
POST /api/journals
```

### Step 3: Review and Edit (if needed)
```bash
# Update journal while in DRAFT
PUT /api/journals/{id}
```

### Step 4: Post Journal
```bash
# Finalize journal - updates GL using the authenticated actor
PUT /api/journals/{id}/post
```

### Step 5: Review Financial Reports
```bash
# Check trial balance
GET /api/accounting-reports/trial-balance

# Get balance sheet
GET /api/accounting-reports/balance-sheet

# Get income statement
GET /api/accounting-reports/income-statement
```

## Validation Rules

1. **Journal Balance:** Total Debits must equal Total Credits
2. **Line Validation:** Every journal has at least two lines; each line has one positive debit or credit only, no negative or zero lines, and no amount precision beyond cents.
3. **Account Validation:** All accounts must exist, belong to the company and be active when the journal is created or posted.
4. **Status Workflow:** DRAFT journals can be posted; a POSTED journal can be
   reversed, which posts an offsetting journal and marks the original REVERSED.
5. **Edit Restrictions:** Only directly entered DRAFT journals can be deleted. Editing a POSTED
   journal is allowed only when enabled for the company; fiscal-year locks
   still apply. Source-linked journals cannot be changed through the generic journal editor.
6. **Fiscal-year posting dates:** A journal may be posted only when its date is
   covered by a configured OPEN fiscal year. Dates in CLOSED years and dates
   before, after, or outside all configured years are rejected; create the
   fiscal year before posting. The same open-year requirement applies when
   changing a posted journal's date. Reopening a closed year reverses its
   closing entry on that fiscal year's end date, within the reopened year.

## Error Handling

Common errors you may encounter:

| Error | Cause | Solution |
|-------|-------|----------|
| Journal is not balanced | Debits ≠ Credits | Adjust entries so debits equal credits |
| Invalid journal line | A line is zero, negative, has both sides populated, or exceeds cents precision | Correct the line so exactly one positive amount is entered |
| Inactive accounts cannot be used | A selected account is inactive | Choose an active account |
| Only DRAFT journals can be posted | Trying to post non-draft | Check journal status |
| Only POSTED journals can be reversed | Trying to reverse draft/already reversed | Post the journal first |
| Source journals must be reversed through their source workflow | A document-generated entry was selected | Cancel or correct the originating document in its own module |
| Account does not exist | Invalid account ID | Create account first in Chart of Accounts |
| No open fiscal year covers this date | Posting date is outside all configured OPEN years | Create the fiscal year before posting |

## Best Practices

1. **Use Reference Numbers:** Always link to source documents (Invoice, PO, etc.)
2. **Clear Narratives:** Enter descriptive text for audit trail
3. **Balanced Approach:** Ensure every debit has corresponding credit
4. **Regular Reviews:** Check trial balance regularly
5. **Reversal not Delete:** Use reversal for posted entries instead of deletion

## Audit Trail

All journals maintain:
- Creation timestamp
- Posted date and posted by user
- Current status
- Reference to source documents
- Complete entry details

This ensures full compliance and traceability for accounting and tax purposes.
