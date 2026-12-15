package com.cogitosum.service;

import com.cogitosum.dto.TaxContributionDTO;
import com.cogitosum.dto.TaxFilingPeriodDTO;
import com.cogitosum.dto.TaxFilingSettlementDTO;
import com.cogitosum.dto.TaxReturnLineDTO;
import com.cogitosum.dto.TaxReturnLineDetailDTO;
import com.cogitosum.dto.TaxReturnRowDTO;
import com.cogitosum.entity.*;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.CreditCardChargeRepository;
import com.cogitosum.repository.CreditNoteRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.TaxAgencyRepository;
import com.cogitosum.repository.TaxFilingPeriodRepository;
import com.cogitosum.repository.TaxFilingSettlementRepository;
import com.cogitosum.repository.TaxReturnRowSnapshotRepository;
import com.cogitosum.repository.WrittenChequeRepository;
import com.cogitosum.repository.SupplierCreditNoteRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class TaxFilingService {

    public static final String CRA_CODE = "CRA";
    public static final String RQ_CODE = "RQ";
    public static final String MRQ2013_CODE = "MRQ2013";

    @Autowired
    private TaxFilingPeriodRepository periodRepository;

    @Autowired
    private TaxReturnRowSnapshotRepository returnRowSnapshotRepository;

    @Autowired
    private TaxFilingSettlementRepository settlementRepository;

    @Autowired
    private TaxAgencyRepository agencyRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private CreditNoteRepository creditNoteRepository;

    @Autowired
    private SupplierCreditNoteRepository supplierCreditNoteRepository;

    @Autowired
    private BillRepository billRepository;

    @Autowired
    private CreditCardChargeRepository creditCardChargeRepository;

    @Autowired
    private WrittenChequeRepository chequeRepository;

    @Autowired
    private ChartOfAccountRepository accountRepository;

    @Autowired
    private GeneralJournalService journalService;

    @Autowired
    private CurrentCompanyContext companyContext;

    @Autowired
    private TaxCodeService taxCodeService;

    @Autowired
    private BillService billService;

    @Transactional
    public TaxFilingPeriod createPeriod(Long agencyId, LocalDate start, LocalDate end) {
        if (start == null || end == null || start.isAfter(end)) {
            throw new IllegalArgumentException("A valid tax filing period date range is required");
        }
        Long companyId = companyContext.requireCompanyId();
        TaxAgency agency = agencyRepository.findByIdAndCompanyId(agencyId, companyId)
            .orElseThrow(() -> new IllegalArgumentException("Agency not found: " + agencyId));
        if (!Boolean.TRUE.equals(agency.getActive())) {
            throw new IllegalArgumentException("Inactive tax agencies cannot be used for new filing periods");
        }
        boolean overlaps = periodRepository.findByCompanyIdAndAgencyId(companyId, agencyId).stream()
                .filter(period -> period.getStatus() != TaxFilingStatus.CANCELLED)
                .anyMatch(period -> !end.isBefore(period.getPeriodStart())
                        && !start.isAfter(period.getPeriodEnd()));
        if (overlaps) {
            throw new IllegalArgumentException("Tax filing periods for the same agency cannot overlap");
        }
        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setCompany(companyContext.requireCompany());
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);
        period.setStatus(TaxFilingStatus.OPEN);
        period.setTaxCollected(BigDecimal.ZERO);
        period.setTaxItc(BigDecimal.ZERO);
        period.setNetOwing(BigDecimal.ZERO);
        return periodRepository.save(period);
    }

    @Transactional
    public TaxFilingPeriod calculate(Long periodId) {
        TaxFilingPeriod period = periodRepository.findLockedByIdAndCompanyId(periodId, companyContext.requireCompanyId())
            .orElseThrow(() -> new IllegalArgumentException("Period not found: " + periodId));
        if (period.getStatus() != TaxFilingStatus.OPEN
                && period.getStatus() != TaxFilingStatus.CALCULATED) {
            throw new IllegalStateException("Only an open or calculated period can be recalculated");
        }
        List<TaxReturnLineDTO> returnLines = getReturnLineBreakdown(period);
        boolean genericAgency = !Set.of(CRA_CODE, RQ_CODE, MRQ2013_CODE)
                .contains(period.getAgency().getCode());
        BigDecimal collected = genericAgency
                ? sumReturnLineAmounts(returnLines, "SALES")
                : sumTaxCollected(period.getAgency(), period.getPeriodStart(), period.getPeriodEnd());
        BigDecimal itc = genericAgency
                ? sumReturnLineAmounts(returnLines, "PURCHASES")
                : sumItc(period.getAgency(), period.getPeriodStart(), period.getPeriodEnd());
        period.setTaxCollected(collected);
        period.setTaxItc(itc);
        period.setNetOwing(collected.subtract(itc));
        period.setStatus(TaxFilingStatus.CALCULATED);
        return periodRepository.save(period);
    }

    @Transactional
    public TaxFilingPeriod file(Long periodId, String postedBy) {
        TaxFilingPeriod period = periodRepository.findLockedByIdAndCompanyId(periodId, companyContext.requireCompanyId())
            .orElseThrow(() -> new IllegalArgumentException("Period not found: " + periodId));
        if (period.getStatus() != TaxFilingStatus.CALCULATED && period.getStatus() != TaxFilingStatus.OPEN) {
            throw new IllegalStateException("Period must be OPEN or CALCULATED to file. Current: " + period.getStatus());
        }
        List<TaxReturnLineDTO> returnLines = getReturnLineBreakdown(period);
        if (hasUnmappedReturnLineAmounts(period, returnLines)) {
            throw new IllegalStateException("Tax return lines must be configured for all non-zero amounts before filing");
        }
        List<TaxReturnRowDTO> returnRows = getTaxReturnRows(period, returnLines);
        boolean genericAgency = !Set.of(CRA_CODE, RQ_CODE, MRQ2013_CODE)
                .contains(period.getAgency().getCode());
        BigDecimal collected = genericAgency
                ? sumReturnLineAmounts(returnLines, "SALES")
                : returnBalance(returnRows, "105").add(returnBalance(returnRows, "205"));
        BigDecimal itc = genericAgency
                ? sumReturnLineAmounts(returnLines, "PURCHASES")
                : returnBalance(returnRows, "108").add(returnBalance(returnRows, "208"));
        BigDecimal net = returnBalanceByDescription(returnRows, "tax.detail.returnLinePayable");

        period.setTaxCollected(collected);
        period.setTaxItc(itc);
        period.setNetOwing(net);
        period.setFiledDate(LocalDate.now());
        List<TaxReturnRowSnapshot> snapshots = new ArrayList<>(returnRows.size());
        for (int index = 0; index < returnRows.size(); index++) {
            TaxReturnRowDTO row = returnRows.get(index);
            TaxReturnRowSnapshot snapshot = new TaxReturnRowSnapshot();
            snapshot.setPeriod(period);
            snapshot.setDisplayOrder(index);
            snapshot.setDescriptionKey(row.descriptionKey());
            snapshot.setLine(row.line());
            snapshot.setAmount(row.amount());
            snapshot.setBalance(row.balance());
            snapshot.setTotal(row.total());
            snapshot.setUnmapped(row.unmapped());
            snapshots.add(snapshot);
        }
        returnRowSnapshotRepository.saveAll(snapshots);

        // The filing journal reclassifies collected tax and clears recoverable input tax.
        GeneralJournal filingJournal = buildItcAdjustmentJournal(period, returnRows);
        if (filingJournal != null) {
            GeneralJournal saved = journalService.createJournal(filingJournal);
            GeneralJournal posted = journalService.postJournal(saved.getId(), postedBy);
            period.setFilingJournal(posted);
        }

        period.setStatus(net.signum() == 0 ? TaxFilingStatus.SETTLED : TaxFilingStatus.FILED);
        return periodRepository.save(period);
    }

    @Transactional
    public TaxFilingPeriod recordPayment(Long periodId, String bankAccountNumber, LocalDate paymentDate, String postedBy) {
        TaxFilingPeriod period = periodRepository.findByIdAndCompanyId(
                periodId, companyContext.requireCompanyId())
                .orElseThrow(() -> new IllegalArgumentException("Period not found: " + periodId));
        if (period.getNetOwing() == null || period.getNetOwing().signum() <= 0) {
            throw new IllegalStateException("This filing does not have a payable balance to settle");
        }
        return recordSettlement(periodId, bankAccountNumber, paymentDate, outstandingSettlement(periodId),
                postedBy);
    }

    @Transactional
    public TaxFilingPeriod recordSettlement(
            Long periodId, String bankAccountNumber, LocalDate settlementDate,
            BigDecimal amount, String postedBy) {
        Long companyId = companyContext.requireCompanyId();
        TaxFilingPeriod period = periodRepository.findLockedByIdAndCompanyId(periodId, companyId)
            .orElseThrow(() -> new IllegalArgumentException("Period not found: " + periodId));
        if (period.getStatus() != TaxFilingStatus.FILED) {
            throw new IllegalStateException("Period must be FILED before recording a settlement. Current: "
                    + period.getStatus());
        }
        if (period.getNetOwing() == null || period.getNetOwing().signum() == 0) {
            throw new IllegalStateException("A zero-balance filing does not require a bank settlement");
        }
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
            throw new IllegalArgumentException("Settlement amount must be positive and have at most two decimals");
        }
        if (postedBy == null || postedBy.isBlank()) {
            throw new IllegalArgumentException("The authenticated actor is required");
        }
        BigDecimal outstanding = outstandingSettlement(periodId);
        if (amount.compareTo(outstanding) > 0) {
            throw new IllegalArgumentException("Settlement cannot exceed the remaining filing balance");
        }

        ChartOfAccount bank = accountRepository.findByCompanyIdAndAccountNumber(companyId, bankAccountNumber)
            .orElseThrow(() -> new IllegalArgumentException("Bank account not found: " + bankAccountNumber));
        if (!Boolean.TRUE.equals(bank.getActive())
                || bank.getAccountType() != AccountType.ASSET
                || bank.getCategory() != AccountCategory.BANK) {
            throw new IllegalArgumentException(
                    "Tax payment requires an active bank account: " + bankAccountNumber);
        }

        boolean refund = period.getNetOwing().signum() < 0;
        GeneralJournal paymentJournal = buildPaymentJournal(period, bank, settlementDate,
                refund ? amount.negate() : amount);
        GeneralJournal saved = journalService.createJournal(paymentJournal);
        GeneralJournal posted = journalService.postJournal(saved.getId(), postedBy);

        TaxFilingSettlement settlement = new TaxFilingSettlement();
        settlement.setCompany(companyContext.requireCompany());
        settlement.setPeriod(period);
        settlement.setType(refund ? TaxFilingSettlementType.REFUND : TaxFilingSettlementType.PAYMENT);
        settlement.setAmount(amount);
        settlement.setSettlementDate(settlementDate == null ? LocalDate.now() : settlementDate);
        settlement.setBankAccount(bank);
        settlement.setJournal(posted);
        settlement.setPostedBy(postedBy.trim());
        settlementRepository.save(settlement);

        period.setPaymentJournal(posted);
        if (amount.compareTo(outstanding) == 0) {
            period.setPaidDate(settlementDate == null ? LocalDate.now() : settlementDate);
            period.setStatus(refund ? TaxFilingStatus.REFUNDED : TaxFilingStatus.PAID);
        }
        return periodRepository.save(period);
    }

    private BigDecimal outstandingSettlement(Long periodId) {
        TaxFilingPeriod period = periodRepository.findByIdAndCompanyId(
                periodId, companyContext.requireCompanyId())
                .orElseThrow(() -> new IllegalArgumentException("Period not found: " + periodId));
        BigDecimal settled = settlementRepository
                .findByCompanyIdAndPeriodIdOrderBySettlementDateAscIdAsc(
                        companyContext.requireCompanyId(), periodId).stream()
                .map(TaxFilingSettlement::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return period.getNetOwing().abs().subtract(settled);
    }

    public Optional<TaxFilingPeriod> getById(Long id) {
        return periodRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
    }

    @Transactional(readOnly = true)
    public List<TaxFilingPeriodDTO> getApiPeriods(Long agencyId) {
        List<TaxFilingPeriod> periods = agencyId == null ? getAll() : getByAgency(agencyId);
        return periods.stream().map(this::toApiPeriod).toList();
    }

    @Transactional(readOnly = true)
    public Optional<TaxFilingPeriodDTO> getApiPeriod(Long id) {
        return getById(id).map(this::toApiPeriod);
    }

    @Transactional(readOnly = true)
    public List<TaxFilingSettlementDTO> getSettlementHistory(Long periodId) {
        Long companyId = companyContext.requireCompanyId();
        if (periodRepository.findByIdAndCompanyId(periodId, companyId).isEmpty()) {
            throw new IllegalArgumentException("Period not found: " + periodId);
        }
        return settlementRepository.findByCompanyIdAndPeriodIdOrderBySettlementDateAscIdAsc(
                        companyId, periodId).stream()
                .map(this::toApiSettlement)
                .toList();
    }

    @Transactional(readOnly = true)
    public BigDecimal getOutstandingSettlementAmount(Long periodId) {
        return outstandingSettlement(periodId);
    }

    private TaxFilingPeriodDTO toApiPeriod(TaxFilingPeriod period) {
        List<TaxFilingSettlementDTO> settlements = settlementRepository
                .findByCompanyIdAndPeriodIdOrderBySettlementDateAscIdAsc(
                        companyContext.requireCompanyId(), period.getId())
                .stream()
                .map(this::toApiSettlement)
                .toList();
        return new TaxFilingPeriodDTO(
                period.getId(),
                period.getAgency().getId(),
                period.getAgency().getCode(),
                period.getAgency().getName(),
                period.getPeriodStart(),
                period.getPeriodEnd(),
                period.getStatus(),
                period.getTaxCollected(),
                period.getTaxItc(),
                period.getNetOwing(),
                period.getFiledDate(),
                period.getPaidDate(),
                period.getFilingJournal() == null ? null : period.getFilingJournal().getId(),
                period.getPaymentJournal() == null ? null : period.getPaymentJournal().getId(),
                settlements);
    }

    private TaxFilingSettlementDTO toApiSettlement(TaxFilingSettlement settlement) {
        return new TaxFilingSettlementDTO(
                settlement.getId(),
                settlement.getType(),
                settlement.getAmount(),
                settlement.getSettlementDate(),
                settlement.getBankAccount() == null ? null : settlement.getBankAccount().getAccountNumber(),
                settlement.getJournal() == null ? null : settlement.getJournal().getId(),
                settlement.getPostedBy());
    }

    @Transactional(readOnly = true)
    public Optional<TaxReturnReportData> getFiledReturnReport(Long periodId) {
        return periodRepository.findByIdAndCompanyId(periodId, companyContext.requireCompanyId())
                .filter(period -> isFiledStatus(period.getStatus()))
                .map(period -> {
                    List<TaxReturnRowSnapshot> snapshots =
                            returnRowSnapshotRepository.findByPeriodIdOrderByDisplayOrderAsc(periodId);
                    boolean reconstructed = snapshots.isEmpty();
                    List<TaxReturnRowDTO> rows = reconstructed
                            ? getTaxReturnRows(period, getReturnLineBreakdown(period))
                            : snapshots.stream().map(snapshot -> new TaxReturnRowDTO(
                                    snapshot.getDescriptionKey(),
                                    snapshot.getLine(),
                                    snapshot.getAmount(),
                                    snapshot.getBalance(),
                                    snapshot.isTotal(),
                                    snapshot.isUnmapped())).toList();
                    Company company = period.getCompany();
                    String companyName = company.getLegalName() == null || company.getLegalName().isBlank()
                            ? company.getName() : company.getLegalName();
                    return new TaxReturnReportData(
                            companyName,
                            period.getAgency().getName(),
                            period.getPeriodStart(),
                            period.getPeriodEnd(),
                            rows,
                            reconstructed);
                });
    }

    public record TaxReturnReportData(
            String companyName,
            String agencyName,
            LocalDate periodStart,
            LocalDate periodEnd,
            List<TaxReturnRowDTO> rows,
            boolean reconstructed) {
    }

    public List<TaxFilingPeriod> getByAgency(Long agencyId) {
        return periodRepository.findByCompanyIdAndAgencyId(companyContext.requireCompanyId(), agencyId);
    }

    public List<TaxFilingPeriod> getAll() {
        return periodRepository.findAllByCompanyId(companyContext.requireCompanyId());
    }

    public FilterPeriodRanges getDateFilterPeriods(LocalDate asOfDate) {
        List<TaxFilingPeriod> periods = getAll();
        Comparator<TaxFilingPeriod> byPeriod = Comparator
                .comparing(TaxFilingPeriod::getPeriodStart)
                .thenComparing(TaxFilingPeriod::getPeriodEnd)
                .thenComparing(period -> period.getAgency().getCode(), String.CASE_INSENSITIVE_ORDER);

        TaxFilingPeriod currentPeriod = periods.stream()
                .filter(period -> period.getStatus() == TaxFilingStatus.OPEN
                        || period.getStatus() == TaxFilingStatus.CALCULATED)
                .filter(period -> !period.getPeriodStart().isAfter(asOfDate))
                .max(byPeriod)
                .orElse(null);
        DateRange current = currentPeriod == null ? null : dateRange(currentPeriod);
        DateRange previous = periods.stream()
                .filter(period -> isFiledStatus(period.getStatus()))
                .filter(period -> !period.getPeriodEnd().isAfter(asOfDate))
                .filter(period -> current == null || period.getPeriodEnd().isBefore(current.startDate()))
                .filter(period -> currentPeriod == null
                        || period.getAgency().getId().equals(currentPeriod.getAgency().getId()))
                .max(byPeriod)
                .map(TaxFilingService::dateRange)
                .orElse(null);
        return new FilterPeriodRanges(current, previous);
    }

    private static DateRange dateRange(TaxFilingPeriod period) {
        return new DateRange(period.getAgency().getCode(), period.getPeriodStart(), period.getPeriodEnd());
    }

    public record DateRange(String agencyCode, LocalDate startDate, LocalDate endDate) {
    }

    public record FilterPeriodRanges(DateRange current, DateRange previous) {
    }

    @Transactional
    public void cancel(Long periodId) {
        TaxFilingPeriod period = periodRepository.findLockedByIdAndCompanyId(
                periodId, companyContext.requireCompanyId())
            .orElseThrow(() -> new IllegalArgumentException("Period not found: " + periodId));
        if (period.getStatus() != TaxFilingStatus.OPEN
                && period.getStatus() != TaxFilingStatus.CALCULATED) {
            throw new IllegalStateException("Only an open or calculated period can be cancelled");
        }
        period.setStatus(TaxFilingStatus.CANCELLED);
        periodRepository.save(period);
    }

    private boolean isFiledStatus(TaxFilingStatus status) {
        return status == TaxFilingStatus.FILED
                || status == TaxFilingStatus.PAID
                || status == TaxFilingStatus.REFUNDED
                || status == TaxFilingStatus.SETTLED;
    }

    private boolean isIssuedInvoice(Invoice invoice) {
        return invoice.getStatus() != InvoiceStatus.DRAFT
                && invoice.getStatus() != InvoiceStatus.CANCELLED;
    }

    public List<TaxContributionDTO> getTaxCollectedDetail(TaxAgency agency, LocalDate start, LocalDate end) {
        companyContext.requireCurrentCompany(agency);
        List<Invoice> invoices = invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                companyContext.requireCompanyId(), start, end);
        List<TaxContributionDTO> details = new ArrayList<>();
        for (Invoice inv : invoices) {
            if (!isIssuedInvoice(inv)) continue;
            BigDecimal contribution = snapshotTaxContribution(inv.getTaxLines(), agency, true);
            if (contribution == null) {
                contribution = taxContribution(inv, agency);
            }
            if (contribution.compareTo(BigDecimal.ZERO) != 0) {
                details.add(new TaxContributionDTO(
                    inv.getId(),
                    "INVOICE",
                    inv.getInvoiceNumber(),
                    inv.getInvoiceDate(),
                    inv.getCustomer() != null ? inv.getCustomer().getBusinessName() : "Unknown Customer",
                    contribution
                ));
            }
        }
        for (CreditNote note : issuedCreditNotes(start, end)) {
            BigDecimal contribution = snapshotTaxContribution(note.getTaxLines(), agency, true);
            if (contribution == null) {
                contribution = taxContribution(note.getGstAmount(), note.getHstAmount(),
                        note.getQstAmount(), agency);
            }
            contribution = contribution.negate();
            if (contribution.signum() != 0) {
                details.add(new TaxContributionDTO(note.getId(), "CREDIT_NOTE",
                        note.getCreditNoteNumber(), note.getCreditNoteDate(),
                        note.getInvoice().getCustomer().getBusinessName(), contribution));
            }
        }
        details.addAll(journalTaxDetails(agency, start, end, false));
        details.sort(Comparator.comparing(TaxContributionDTO::getDate).reversed());
        return details;
    }

    public List<TaxContributionDTO> getItcDetail(TaxAgency agency, LocalDate start, LocalDate end) {
        companyContext.requireCurrentCompany(agency);
        List<Bill> bills = billRepository.findByCompanyIdAndBillDateBetweenOrderByBillDateDesc(
                companyContext.requireCompanyId(), start, end);
        List<TaxContributionDTO> details = new ArrayList<>();
        for (Bill bill : bills) {
            if (bill.getStatus() == BillStatus.CANCELLED || bill.getStatus() == BillStatus.DRAFT) continue;
            BigDecimal contribution = snapshotTaxContribution(bill.getTaxLines(), agency, false);
            if (contribution == null) {
                contribution = billTaxContribution(bill, agency);
            }
            if (contribution.compareTo(BigDecimal.ZERO) != 0) {
                details.add(new TaxContributionDTO(
                    bill.getId(),
                    "BILL",
                    bill.getBillNumber(),
                    bill.getBillDate(),
                    bill.getVendor() != null ? bill.getVendor().getBusinessName() : "Unknown Vendor",
                    contribution
                ));
            }
        }
        for (SupplierCreditNote note : supplierCredits(start, end)) {
            BigDecimal contribution = supplierCreditTaxContribution(note, agency).negate();
            if (contribution.signum() != 0) {
                details.add(new TaxContributionDTO(note.getId(), "SUPPLIER_CREDIT",
                        note.getCreditNumber(), note.getCreditDate(),
                        note.getSourceBill().getVendor().getBusinessName(), contribution));
            }
        }
        for (CreditCardCharge charge : creditCardChargeRepository
                .findByCompanyIdAndChargeDateBetweenOrderByChargeDateDescIdDesc(
                        companyContext.requireCompanyId(), start, end)) {
            if (charge.getStatus() != CreditCardChargeStatus.POSTED) {
                continue;
            }
            BigDecimal contribution = snapshotTaxContribution(charge.getTaxLines(), agency, false);
            if (contribution == null) {
                contribution = creditCardChargeTaxContribution(charge, agency);
            }
            if (contribution.compareTo(BigDecimal.ZERO) != 0) {
                details.add(new TaxContributionDTO(
                        charge.getId(), "CREDIT_CARD_CHARGE", "CC-" + charge.getId(),
                        charge.getChargeDate(),
                        charge.getVendor() == null ? "" : charge.getVendor().getBusinessName(),
                        contribution));
            }
        }
        for (WrittenCheque cheque : chequeRepository
                .findByCompanyIdAndChequeDateBetweenOrderByChequeDateDescIdDesc(
                        companyContext.requireCompanyId(), start, end)) {
            if (!isIssuedCheque(cheque)) {
                continue;
            }
            BigDecimal contribution = chequeTaxContribution(cheque, agency);
            if (contribution.compareTo(BigDecimal.ZERO) != 0) {
                details.add(new TaxContributionDTO(
                        cheque.getId(), "CHEQUE", cheque.getChequeNumber(), cheque.getChequeDate(),
                        cheque.getVendor() == null ? "" : cheque.getVendor().getBusinessName(),
                        contribution));
            }
        }
        details.addAll(journalTaxDetails(agency, start, end, true));
        details.sort(Comparator.comparing(TaxContributionDTO::getDate).reversed());
        return details;
    }

    public List<TaxReturnLineDTO> getReturnLineBreakdown(TaxFilingPeriod period) {
        Map<ReturnLineKey, BigDecimal> totals = new LinkedHashMap<>();
        TaxAgency agency = period.getAgency();
        List<TaxItem> agencyItems = taxCodeService.getItemsByAgency(agency.getId());
        Map<String, TaxCode> taxCodesByCode = new HashMap<>();
        for (TaxCode taxCode : taxCodeService.getAllCodes()) {
            taxCodesByCode.put(taxCode.getCode(), taxCode);
        }

        for (Invoice invoice : invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
            if (!isIssuedInvoice(invoice)) continue;
            if (!invoice.getTaxLines().isEmpty()) {
                addSnapshotReturnLines(totals, "SALES", invoice.getTaxLines(), agency, false);
                continue;
            }
            TaxCode taxCode = taxCodesByCode.get(invoice.getTaxRegime());
            List<TaxItem> items = taxItemsFor(taxCode, agencyItems, agency, true);
            addDocumentReturnLines(totals, "SALES", agency, items, true,
                    invoice.getSubtotal(), invoice.getGstAmount(), invoice.getHstAmount(), invoice.getQstAmount());
        }
        for (CreditNote note : issuedCreditNotes(period.getPeriodStart(), period.getPeriodEnd())) {
            if (!note.getTaxLines().isEmpty()) {
                addSnapshotReturnLines(totals, "SALES", note.getTaxLines(), agency, true);
                continue;
            }
            TaxCode taxCode = taxCodesByCode.get(note.getInvoice().getTaxRegime());
            List<TaxItem> items = taxItemsFor(taxCode, agencyItems, agency, true);
            addDocumentReturnLines(totals, "SALES", agency, items, true,
                    zeroIfNull(note.getSubtotal()).negate(), zeroIfNull(note.getGstAmount()).negate(),
                    zeroIfNull(note.getHstAmount()).negate(), zeroIfNull(note.getQstAmount()).negate());
        }

        for (Bill bill : billRepository.findByCompanyIdAndBillDateBetweenOrderByBillDateDesc(
                companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
            if (bill.getStatus() == BillStatus.CANCELLED || bill.getStatus() == BillStatus.DRAFT) continue;
            if (!bill.getTaxLines().isEmpty()) {
                addSnapshotReturnLines(totals, "PURCHASES", bill.getTaxLines(), agency, false);
                continue;
            }
            String taxRegime = bill.getTaxRegime();
            if (taxRegime == null || taxRegime.isBlank()) {
                taxRegime = bill.getVendor() == null ? null : bill.getVendor().getProvince();
            }
            TaxCode taxCode = taxCodesByCode.get(taxRegime);
            List<TaxItem> items = taxItemsFor(taxCode, agencyItems, agency, false);
            addDocumentReturnLines(totals, "PURCHASES", agency, items, false,
                    bill.getSubtotal(), bill.getGstAmount(), bill.getHstAmount(), bill.getQstAmount());
        }

        for (SupplierCreditNote note : supplierCredits(period.getPeriodStart(), period.getPeriodEnd())) {
            for (SupplierCreditTaxLine taxLine : note.getTaxLines()) {
                if (!supplierCreditTaxBelongsToAgency(taxLine, agency)
                        || !hasConfiguredSupplierItcAccount(taxLine)) {
                    continue;
                }
                addReturnLineAmount(totals, "PURCHASES", taxLine.getPurchaseReturnLine(),
                        taxLine.getTaxAmount().negate());
            }
        }

        for (CreditCardCharge charge : creditCardChargeRepository
                .findByCompanyIdAndChargeDateBetweenOrderByChargeDateDescIdDesc(
                        companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
            if (charge.getStatus() != CreditCardChargeStatus.POSTED) {
                continue;
            }
            if (!charge.getTaxLines().isEmpty()) {
                addSnapshotReturnLines(totals, "PURCHASES", charge.getTaxLines(), agency, false);
                continue;
            }
            List<TaxItem> items = taxItemsFor(
                    taxCodesByCode.get(charge.getTaxRegime()), agencyItems, agency, false);
            Map<String, BigDecimal> components = creditCardChargeTaxComponents(charge);
            addDocumentReturnLines(totals, "PURCHASES", agency, items, false,
                    charge.getNetAmount(), components.get("GST"), components.get("HST"), components.get("QST"));
        }

        for (WrittenCheque cheque : chequeRepository
                .findByCompanyIdAndChequeDateBetweenOrderByChequeDateDescIdDesc(
                        companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
            if (!isIssuedCheque(cheque)) {
                continue;
            }
            for (ChequeExpense expense : cheque.getExpenses()) {
                if (!expense.getTaxLines().isEmpty()) {
                    addSnapshotReturnLines(totals, "PURCHASES", expense.getTaxLines(), agency, false);
                    continue;
                }
                for (ChequeTaxContribution contribution : chequeTaxContributions(
                        expense, taxCodesByCode, agency)) {
                    addReturnLineAmount(totals, "PURCHASES",
                            contribution.item().getPurchaseReturnLine(), contribution.amount());
                }
            }
        }

        for (JournalTaxContribution contribution : journalTaxContributions(
                agency, period.getPeriodStart(), period.getPeriodEnd(), false)) {
            addReturnLineAmount(totals, "SALES", salesReturnLine(contribution.entry()),
                    contribution.amount());
        }
        for (JournalTaxContribution contribution : journalTaxContributions(
                agency, period.getPeriodStart(), period.getPeriodEnd(), true)) {
            addReturnLineAmount(totals, "PURCHASES", purchaseReturnLine(contribution.entry()),
                    contribution.amount());
        }

        return totals.entrySet().stream()
                .filter(entry -> entry.getValue().compareTo(BigDecimal.ZERO) != 0)
                .map(entry -> new TaxReturnLineDTO(
                        entry.getKey().type(), entry.getKey().returnLine(), entry.getValue()))
                .toList();
    }

    public boolean hasUnmappedReturnLineAmounts(TaxFilingPeriod period) {
        return hasUnmappedReturnLineAmounts(period, getReturnLineBreakdown(period));
    }

    public boolean hasUnmappedReturnLineAmounts(TaxFilingPeriod period, List<TaxReturnLineDTO> returnLines) {
        return returnLines.stream()
                .anyMatch(line -> line.amount().signum() != 0
                        && !isSupportedReturnLine(period.getAgency().getCode(), line));
    }

    public List<TaxReturnRowDTO> getTaxReturnRows(
            TaxFilingPeriod period, List<TaxReturnLineDTO> returnLines) {
        String agencyCode = period.getAgency().getCode();
        if (!Set.of(CRA_CODE, RQ_CODE, MRQ2013_CODE).contains(agencyCode)) {
            List<TaxReturnRowDTO> genericRows = new ArrayList<>();
            for (TaxReturnLineDTO line : returnLines) {
                if (line.returnLine() == null) {
                    genericRows.add(new TaxReturnRowDTO(
                            "tax.detail.returnLineUnmapped", line.type(), line.amount(), null, false, true));
                } else {
                    genericRows.add(new TaxReturnRowDTO(
                            "tax.detail.configuredReturnLine", line.returnLine(),
                            line.amount(), null, false, false));
                }
            }
            BigDecimal netPayable = sumReturnLineAmounts(returnLines, "SALES")
                    .subtract(sumReturnLineAmounts(returnLines, "PURCHASES"));
            genericRows.add(row("tax.detail.returnLinePayable", null, null, netPayable, true));
            return genericRows;
        }
        BigDecimal salesRevenue = sumSalesRevenue(period);
        BigDecimal gstHstCollected = returnLineAmount(returnLines, "SALES", "103")
                .add(returnLineAmount(returnLines, "SALES", "104"));
        BigDecimal gstHstItcs = returnLineAmount(returnLines, "PURCHASES", "106")
                .add(returnLineAmount(returnLines, "PURCHASES", "107"));
        BigDecimal qstCollected = returnLineAmount(returnLines, "SALES", "203")
                .add(returnLineAmount(returnLines, "SALES", "204"));
        BigDecimal qstItcs = returnLineAmount(returnLines, "PURCHASES", "206")
                .add(returnLineAmount(returnLines, "PURCHASES", "207"));

        BigDecimal gstHstTotal = gstHstCollected;
        BigDecimal gstHstItcTotal = gstHstItcs;
        BigDecimal netGstHst = gstHstTotal.subtract(gstHstItcTotal);
        BigDecimal gstHstOtherCredits = BigDecimal.ZERO;
        BigDecimal gstHstBalance = netGstHst.subtract(gstHstOtherCredits);
        BigDecimal gstHstPayable = gstHstBalance;

        BigDecimal qstTotal = qstCollected;
        BigDecimal qstItcTotal = qstItcs;
        BigDecimal netQst = qstTotal.subtract(qstItcTotal);
        BigDecimal qstOtherCredits = BigDecimal.ZERO;
        BigDecimal netQstPayable = netQst.subtract(qstOtherCredits);
        BigDecimal qstPayable = netQstPayable;

        List<TaxReturnRowDTO> rows = new ArrayList<>();
        rows.add(row("tax.detail.returnLine101", "101", salesRevenue, null, false));
        rows.add(row("tax.detail.returnLine103", "103",
                returnLineAmount(returnLines, "SALES", "103"), null, false));
        rows.add(row("tax.detail.returnLine104", "104",
                returnLineAmount(returnLines, "SALES", "104"), null, false));
        rows.add(row("tax.detail.returnLine105", "105", null, gstHstTotal, true));
        rows.add(row("tax.detail.returnLine106", "106",
                returnLineAmount(returnLines, "PURCHASES", "106"), null, false));
        rows.add(row("tax.detail.returnLine107", "107",
                returnLineAmount(returnLines, "PURCHASES", "107"), null, false));
        rows.add(row("tax.detail.returnLine108", "108", null, gstHstItcTotal, true));
        rows.add(row("tax.detail.returnLine109", "109", null, netGstHst, true));
        rows.add(row("tax.detail.returnLine110", "110", BigDecimal.ZERO, null, false));
        rows.add(row("tax.detail.returnLine111", "111", BigDecimal.ZERO, null, false));
        rows.add(row("tax.detail.returnLine112", "112", null, gstHstOtherCredits, true));
        rows.add(row("tax.detail.returnLine113", "113", null, gstHstBalance, true));
        rows.add(row("tax.detail.returnLine114", "114", BigDecimal.ZERO, null, false));
        rows.add(row("tax.detail.returnLine115", "115", BigDecimal.ZERO, null, false));
        rows.add(row("tax.detail.returnLine116", "116", null, gstHstPayable, true));
        rows.add(row("tax.detail.returnLine203", "203",
                returnLineAmount(returnLines, "SALES", "203"), null, false));
        rows.add(row("tax.detail.returnLine204", "204",
                returnLineAmount(returnLines, "SALES", "204"), null, false));
        rows.add(row("tax.detail.returnLine205", "205", null, qstTotal, true));
        rows.add(row("tax.detail.returnLine206", "206",
                returnLineAmount(returnLines, "PURCHASES", "206"), null, false));
        rows.add(row("tax.detail.returnLine207", "207",
                returnLineAmount(returnLines, "PURCHASES", "207"), null, false));
        rows.add(row("tax.detail.returnLine208", "208", null, qstItcTotal, true));
        rows.add(row("tax.detail.returnLine209", "209", null, netQst, true));
        rows.add(row("tax.detail.returnLine210", "210", BigDecimal.ZERO, null, false));
        rows.add(row("tax.detail.returnLine211", "211", BigDecimal.ZERO, null, false));
        rows.add(row("tax.detail.returnLine212", "212", null, qstOtherCredits, true));
        rows.add(row("tax.detail.returnLine213", "213", null, netQstPayable, true));
        rows.add(row("tax.detail.returnLine214", "214", BigDecimal.ZERO, null, false));
        rows.add(row("tax.detail.returnLine216", "216", null, qstPayable, true));
        rows.add(row("tax.detail.returnLinePayable", null, null,
                gstHstPayable.add(qstPayable), true));

        for (TaxReturnLineDTO line : returnLines) {
            if (!isSupportedReturnLine(agencyCode, line) && line.amount().signum() != 0) {
                rows.add(new TaxReturnRowDTO(
                        "tax.detail.returnLineUnmapped",
                        line.returnLine(),
                        line.amount(),
                        null,
                        false,
                        true));
            }
        }
        return rows;
    }

    public List<TaxReturnLineDetailDTO> getReturnLineDetails(TaxFilingPeriod period, String line) {
        if ("101".equals(line)) {
            return salesRevenueDetails(period);
        }
        if (!Set.of(CRA_CODE, RQ_CODE, MRQ2013_CODE).contains(period.getAgency().getCode())) {
            return sourceTaxLineDetails(period, line);
        }
        if (Set.of("103", "104", "106", "107", "203", "204", "206", "207").contains(line)) {
            return sourceTaxLineDetails(period, line);
        }

        List<TaxReturnRowDTO> rows = getTaxReturnRows(period, getReturnLineBreakdown(period));
        return calculationLineDetails(line, rows);
    }

    private List<TaxReturnLineDetailDTO> salesRevenueDetails(TaxFilingPeriod period) {
        List<TaxReturnLineDetailDTO> details = new ArrayList<>();
        for (Invoice invoice : invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
            BigDecimal subtotal = invoice.getSubtotal();
            if (!isIssuedInvoice(invoice)
                    || subtotal == null || subtotal.compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            details.add(new TaxReturnLineDetailDTO(
                    "INVOICE", invoice.getId(), invoice.getInvoiceDate(), invoice.getInvoiceNumber(),
                    invoice.getCustomer() == null ? "" : invoice.getCustomer().getBusinessName(),
                    null, subtotal));
        }
        for (CreditNote note : issuedCreditNotes(period.getPeriodStart(), period.getPeriodEnd())) {
            if (note.getSubtotal() == null || note.getSubtotal().signum() == 0) {
                continue;
            }
            details.add(new TaxReturnLineDetailDTO(
                    "CREDIT_NOTE", note.getId(), note.getCreditNoteDate(), note.getCreditNoteNumber(),
                    note.getInvoice().getCustomer().getBusinessName(), null, note.getSubtotal().negate()));
        }

        for (GeneralJournal journal : journalService.getJournalsByDateRange(
                period.getPeriodStart(), period.getPeriodEnd())) {
            if (journal.getStatus() != JournalStatus.POSTED || !journalService.isDirectlyEntered(journal)) {
                continue;
            }
            for (JournalEntry entry : journal.getEntries()) {
                if (entry.getAccount() == null
                        || entry.getAccount().getAccountType() != AccountType.REVENUE) {
                    continue;
                }
                BigDecimal amount = zeroIfNull(entry.getCredit()).subtract(zeroIfNull(entry.getDebit()));
                if (amount.compareTo(BigDecimal.ZERO) == 0) {
                    continue;
                }
                String description = entry.getAccount().getAccountNumber() + " — "
                        + entry.getAccount().getAccountName();
                if (entry.getDescription() != null && !entry.getDescription().isBlank()) {
                    description += " — " + entry.getDescription();
                }
                details.add(new TaxReturnLineDetailDTO(
                        "JOURNAL", journal.getId(), journal.getJournalDate(),
                        journal.getJournalNumber() + " / " + entry.getLineNumber(),
                        description, null, amount));
            }
        }
        return details;
    }

    private List<TaxReturnLineDetailDTO> sourceTaxLineDetails(TaxFilingPeriod period, String line) {
        TaxAgency agency = period.getAgency();
        boolean sales = Set.of("103", "104", "203", "204").contains(line);
        List<TaxItem> agencyItems = taxCodeService.getItemsByAgency(agency.getId());
        Map<String, TaxCode> taxCodesByCode = new HashMap<>();
        for (TaxCode taxCode : taxCodeService.getAllCodes()) {
            taxCodesByCode.put(taxCode.getCode(), taxCode);
        }

        List<TaxReturnLineDetailDTO> details = new ArrayList<>();
        if (sales) {
            for (Invoice invoice : invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                    companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
                if (!isIssuedInvoice(invoice)) {
                    continue;
                }
                if (!invoice.getTaxLines().isEmpty()) {
                    addSnapshotTaxLineDetails(details, "INVOICE", invoice.getId(), invoice.getInvoiceDate(),
                            invoice.getInvoiceNumber(),
                            invoice.getCustomer() == null ? "" : invoice.getCustomer().getBusinessName(),
                            line, agency, invoice.getTaxLines(), false);
                    continue;
                }
                TaxCode taxCode = taxCodesByCode.get(invoice.getTaxRegime());
                List<TaxItem> items = taxItemsFor(taxCode, agencyItems, agency, true);
                addDocumentTaxLineDetails(details, "INVOICE", invoice.getId(), invoice.getInvoiceDate(),
                        invoice.getInvoiceNumber(),
                        invoice.getCustomer() == null ? "" : invoice.getCustomer().getBusinessName(),
                        line, agency, items, true, invoice.getSubtotal(), invoice.getGstAmount(),
                        invoice.getHstAmount(), invoice.getQstAmount());
            }
            for (CreditNote note : issuedCreditNotes(period.getPeriodStart(), period.getPeriodEnd())) {
                if (!note.getTaxLines().isEmpty()) {
                    addSnapshotTaxLineDetails(details, "CREDIT_NOTE", note.getId(), note.getCreditNoteDate(),
                            note.getCreditNoteNumber(), note.getInvoice().getCustomer().getBusinessName(),
                            line, agency, note.getTaxLines(), true);
                    continue;
                }
                TaxCode taxCode = taxCodesByCode.get(note.getInvoice().getTaxRegime());
                List<TaxItem> items = taxItemsFor(taxCode, agencyItems, agency, true);
                addDocumentTaxLineDetails(details, "CREDIT_NOTE", note.getId(), note.getCreditNoteDate(),
                        note.getCreditNoteNumber(), note.getInvoice().getCustomer().getBusinessName(),
                        line, agency, items, true, zeroIfNull(note.getSubtotal()).negate(),
                        zeroIfNull(note.getGstAmount()).negate(), zeroIfNull(note.getHstAmount()).negate(),
                        zeroIfNull(note.getQstAmount()).negate());
            }
        } else {
            for (Bill bill : billRepository.findByCompanyIdAndBillDateBetweenOrderByBillDateDesc(
                    companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
                if (bill.getStatus() == BillStatus.CANCELLED || bill.getStatus() == BillStatus.DRAFT) {
                    continue;
                }
                if (!bill.getTaxLines().isEmpty()) {
                    addSnapshotTaxLineDetails(details, "BILL", bill.getId(), bill.getBillDate(),
                            bill.getBillNumber(),
                            bill.getVendor() == null ? "" : bill.getVendor().getBusinessName(),
                            line, agency, bill.getTaxLines(), false);
                    continue;
                }
                String taxRegime = bill.getTaxRegime();
                if (taxRegime == null || taxRegime.isBlank()) {
                    taxRegime = bill.getVendor() == null ? null : bill.getVendor().getProvince();
                }
                TaxCode taxCode = taxCodesByCode.get(taxRegime);
                List<TaxItem> items = taxItemsFor(taxCode, agencyItems, agency, false);
                addDocumentTaxLineDetails(details, "BILL", bill.getId(), bill.getBillDate(),
                        bill.getBillNumber(),
                        bill.getVendor() == null ? "" : bill.getVendor().getBusinessName(),
                        line, agency, items, false, bill.getSubtotal(), bill.getGstAmount(),
                        bill.getHstAmount(), bill.getQstAmount());
            }
            for (SupplierCreditNote note : supplierCredits(
                    period.getPeriodStart(), period.getPeriodEnd())) {
                for (SupplierCreditTaxLine taxLine : note.getTaxLines()) {
                    if (!supplierCreditTaxBelongsToAgency(taxLine, agency)
                            || !hasConfiguredSupplierItcAccount(taxLine)
                            || !line.equals(normalizeReturnLine(taxLine.getPurchaseReturnLine()))
                            || taxLine.getTaxAmount().signum() == 0) {
                        continue;
                    }
                    details.add(new TaxReturnLineDetailDTO(
                            "SUPPLIER_CREDIT", note.getId(), note.getCreditDate(),
                            note.getCreditNumber(),
                            taxLine.getTaxItemCode() + " — " + taxLine.getTaxItemName()
                                    + " — " + note.getSourceBill().getVendor().getBusinessName(),
                            null, taxLine.getTaxAmount().negate(),
                            zeroIfNull(taxLine.getTaxableBase()).negate(), taxLine.getTaxRate()));
                }
            }
            for (CreditCardCharge charge : creditCardChargeRepository
                    .findByCompanyIdAndChargeDateBetweenOrderByChargeDateDescIdDesc(
                            companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
                if (charge.getStatus() != CreditCardChargeStatus.POSTED) {
                    continue;
                }
                if (!charge.getTaxLines().isEmpty()) {
                    String partyName = charge.getVendor() == null ? "" : charge.getVendor().getBusinessName();
                    if (charge.getMemo() != null && !charge.getMemo().isBlank()) {
                        partyName = partyName.isBlank() ? charge.getMemo()
                                : partyName + " — " + charge.getMemo();
                    }
                    addSnapshotTaxLineDetails(details, "CREDIT_CARD_CHARGE", charge.getId(),
                            charge.getChargeDate(), "CC-" + charge.getId(), partyName,
                            line, agency, charge.getTaxLines(), false);
                    continue;
                }
                List<TaxItem> items = taxItemsFor(
                        taxCodesByCode.get(charge.getTaxRegime()), agencyItems, agency, false);
                Map<String, BigDecimal> components = creditCardChargeTaxComponents(charge);
                String vendorName = charge.getVendor() == null ? "" : charge.getVendor().getBusinessName();
                if (charge.getMemo() != null && !charge.getMemo().isBlank()) {
                    vendorName = vendorName.isBlank() ? charge.getMemo() : vendorName + " — " + charge.getMemo();
                }
                addDocumentTaxLineDetails(details, "CREDIT_CARD_CHARGE", charge.getId(),
                        charge.getChargeDate(), "CC-" + charge.getId(), vendorName,
                        line, agency, items, false, charge.getNetAmount(), components.get("GST"),
                        components.get("HST"), components.get("QST"));
            }
            for (WrittenCheque cheque : chequeRepository
                    .findByCompanyIdAndChequeDateBetweenOrderByChequeDateDescIdDesc(
                            companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
                if (!isIssuedCheque(cheque)) {
                    continue;
                }
                for (ChequeExpense expense : cheque.getExpenses()) {
                    if (!expense.getTaxLines().isEmpty()) {
                        String partyName = cheque.getVendor() == null ? "" : cheque.getVendor().getBusinessName();
                        if (expense.getMemo() != null && !expense.getMemo().isBlank()) {
                            partyName = partyName.isBlank() ? expense.getMemo()
                                    : partyName + " — " + expense.getMemo();
                        }
                        addSnapshotTaxLineDetails(details, "CHEQUE", cheque.getId(), cheque.getChequeDate(),
                                cheque.getChequeNumber(), partyName, line, agency, expense.getTaxLines(), false);
                        continue;
                    }
                    for (ChequeTaxContribution contribution : chequeTaxContributions(
                            expense, taxCodesByCode, agency)) {
                        if (!line.equals(normalizeReturnLine(
                                contribution.item().getPurchaseReturnLine()))) {
                            continue;
                        }
                        String description = taxItemLabel(contribution.item());
                        if (cheque.getVendor() != null) {
                            description += " — " + cheque.getVendor().getBusinessName();
                        }
                        if (expense.getMemo() != null && !expense.getMemo().isBlank()) {
                            description += " — " + expense.getMemo();
                        }
                        details.add(new TaxReturnLineDetailDTO(
                                "CHEQUE", cheque.getId(), cheque.getChequeDate(), cheque.getChequeNumber(),
                                description, null, contribution.amount(), expense.getAmount(),
                                contribution.item().getRate()));
                    }
                }
            }
        }

        for (JournalTaxContribution contribution : journalTaxContributions(
                agency, period.getPeriodStart(), period.getPeriodEnd(), !sales)) {
            JournalEntry entry = contribution.entry();
            TaxItem item = entry.getTaxItem();
            String itemLine = sales ? salesReturnLine(entry) : purchaseReturnLine(entry);
            if (!line.equals(normalizeReturnLine(itemLine))
                    || contribution.amount().compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            GeneralJournal journal = entry.getJournal();
            details.add(new TaxReturnLineDetailDTO(
                    "JOURNAL", journal.getId(), journal.getJournalDate(),
                    journal.getJournalNumber() + " / " + entry.getLineNumber(),
                    entry.getAccount().getAccountNumber() + " — " + entry.getAccount().getAccountName()
                            + (item == null ? "" : " — " + item.getCode()),
                    null, contribution.amount()));
        }
        return details;
    }

    private void addSnapshotTaxLineDetails(
            List<TaxReturnLineDetailDTO> details,
            String sourceType,
            Long sourceId,
            LocalDate date,
            String documentNumber,
            String partyName,
            String targetLine,
            TaxAgency agency,
            List<TaxDocumentLine> taxLines,
            boolean creditNote) {
        for (TaxDocumentLine taxLine : taxLines) {
            if (!snapshotBelongsToAgency(taxLine, agency)) {
                continue;
            }
            if (!taxLine.isSalesTax() && !hasConfiguredItcAccount(taxLine)) {
                continue;
            }
            String returnLine = normalizeReturnLine(taxLine.isSalesTax()
                    ? taxLine.getSalesReturnLine() : taxLine.getPurchaseReturnLine());
            if (!targetLine.equals(returnLine) || taxLine.getTaxAmount().signum() == 0) {
                continue;
            }
            String description = taxLine.getTaxItemCode() + " — " + taxLine.getTaxItemName();
            if (partyName != null && !partyName.isBlank()) {
                description += " — " + partyName;
            }
            BigDecimal amount = creditNote ? taxLine.getTaxAmount().negate() : taxLine.getTaxAmount();
            details.add(new TaxReturnLineDetailDTO(
                    sourceType, sourceId, date, documentNumber, description, null, amount));
        }
    }

    private void addDocumentTaxLineDetails(
            List<TaxReturnLineDetailDTO> details,
            String sourceType,
            Long sourceId,
            LocalDate date,
            String documentNumber,
            String partyName,
            String targetLine,
            TaxAgency agency,
            List<TaxItem> sourceItems,
            boolean sales,
            BigDecimal subtotal,
            BigDecimal gst,
            BigDecimal hst,
            BigDecimal qst) {
        Map<String, BigDecimal> components = new LinkedHashMap<>();
        components.put("GST", zeroIfNull(gst));
        components.put("HST", zeroIfNull(hst));
        components.put("QST", zeroIfNull(qst));
        for (Map.Entry<String, BigDecimal> component : components.entrySet()) {
            if (!componentApplies(agency.getCode(), component.getKey())
                    || component.getValue().compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            List<TaxItem> componentItems = sourceItems.stream()
                    .filter(item -> item.getAgency() != null
                            && item.getAgency().getId().equals(agency.getId()))
                    .filter(item -> sales
                            ? Boolean.TRUE.equals(item.getForSales())
                            : Boolean.TRUE.equals(item.getForPurchases()))
                    .filter(item -> component.getKey().equals(taxComponent(item)))
                    .toList();
            for (ReturnLineAllocation allocation : returnLineAllocations(
                    component.getValue(), subtotal, componentItems, sales)) {
                if (!targetLine.equals(allocation.returnLine())
                        || allocation.amount().compareTo(BigDecimal.ZERO) == 0) {
                    continue;
                }
                String description = component.getKey();
                if (!allocation.taxItems().isBlank()) {
                    description += " — " + allocation.taxItems();
                }
                if (partyName != null && !partyName.isBlank()) {
                    description += " — " + partyName;
                }
                BigDecimal effectiveRate = subtotal == null || subtotal.signum() == 0
                        ? null
                        : allocation.amount().divide(subtotal, 5, RoundingMode.HALF_UP);
                details.add(new TaxReturnLineDetailDTO(
                        sourceType, sourceId, date, documentNumber, description, null,
                        allocation.amount(), subtotal, effectiveRate));
            }
        }
    }

    private List<TaxReturnLineDetailDTO> calculationLineDetails(String line, List<TaxReturnRowDTO> rows) {
        List<CalculationComponent> components = switch (line) {
            case "105" -> List.of(new CalculationComponent("103", false),
                    new CalculationComponent("104", false));
            case "108" -> List.of(new CalculationComponent("106", false),
                    new CalculationComponent("107", false));
            case "109" -> List.of(new CalculationComponent("105", false),
                    new CalculationComponent("108", true));
            case "112", "110", "111", "114", "115", "210", "211", "212", "214" -> List.of();
            case "113" -> List.of(new CalculationComponent("109", false),
                    new CalculationComponent("112", true));
            case "116" -> List.of(new CalculationComponent("113", false));
            case "205" -> List.of(new CalculationComponent("203", false),
                    new CalculationComponent("204", false));
            case "208" -> List.of(new CalculationComponent("206", false),
                    new CalculationComponent("207", false));
            case "209" -> List.of(new CalculationComponent("205", false),
                    new CalculationComponent("208", true));
            case "213" -> List.of(new CalculationComponent("209", false),
                    new CalculationComponent("212", true));
            case "216" -> List.of(new CalculationComponent("213", false));
            case "payable" -> List.of(new CalculationComponent("116", false),
                    new CalculationComponent("216", false));
            default -> throw new IllegalArgumentException("Unsupported tax return line: " + line);
        };

        List<TaxReturnLineDetailDTO> details = new ArrayList<>();
        for (CalculationComponent component : components) {
            TaxReturnRowDTO source = rows.stream()
                    .filter(row -> component.line().equals(row.line()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Tax return line not found: " + component.line()));
            BigDecimal amount = source.balance() == null ? zeroIfNull(source.amount()) : source.balance();
            if (component.subtract()) {
                amount = amount.negate();
            }
            details.add(new TaxReturnLineDetailDTO(
                    "CALCULATION", null, null, component.line(), null,
                    "tax.detail.formulaContribution", amount));
        }
        if (details.isEmpty()) {
            details.add(new TaxReturnLineDetailDTO(
                    "CALCULATION", null, null, null, null,
                    "tax.detail.noContributions", BigDecimal.ZERO));
        }
        return details;
    }

    private TaxReturnRowDTO row(
            String descriptionKey, String line, BigDecimal amount, BigDecimal balance, boolean total) {
        return new TaxReturnRowDTO(descriptionKey, line, amount, balance, total, false);
    }

    private BigDecimal returnLineAmount(List<TaxReturnLineDTO> lines, String type, String lineNumber) {
        return lines.stream()
                .filter(line -> type.equals(line.type()) && lineNumber.equals(line.returnLine()))
                .map(TaxReturnLineDTO::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal sumReturnLineAmounts(List<TaxReturnLineDTO> lines, String type) {
        return lines.stream()
                .filter(line -> type.equals(line.type()))
                .map(TaxReturnLineDTO::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal returnBalance(List<TaxReturnRowDTO> rows, String lineNumber) {
        return rows.stream()
                .filter(row -> lineNumber.equals(row.line()))
                .map(TaxReturnRowDTO::balance)
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElse(BigDecimal.ZERO);
    }

    private BigDecimal returnBalanceByDescription(List<TaxReturnRowDTO> rows, String descriptionKey) {
        return rows.stream()
                .filter(row -> descriptionKey.equals(row.descriptionKey()))
                .map(TaxReturnRowDTO::balance)
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElse(BigDecimal.ZERO);
    }

    private boolean isSupportedReturnLine(String agencyCode, TaxReturnLineDTO line) {
        if (line.returnLine() == null) {
            return false;
        }
        return switch (agencyCode) {
            case CRA_CODE -> ("SALES".equals(line.type()) && Set.of("103", "104").contains(line.returnLine()))
                    || ("PURCHASES".equals(line.type()) && Set.of("106", "107").contains(line.returnLine()));
            case RQ_CODE -> ("SALES".equals(line.type()) && Set.of("203", "204").contains(line.returnLine()))
                    || ("PURCHASES".equals(line.type()) && Set.of("206", "207").contains(line.returnLine()));
            case MRQ2013_CODE -> ("SALES".equals(line.type())
                    && Set.of("103", "104", "203", "204").contains(line.returnLine()))
                    || ("PURCHASES".equals(line.type())
                    && Set.of("106", "107", "206", "207").contains(line.returnLine()));
            default -> line.returnLine() != null;
        };
    }

    private BigDecimal sumSalesRevenue(TaxFilingPeriod period) {
        BigDecimal total = invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                        companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd()).stream()
                .filter(this::isIssuedInvoice)
                .map(Invoice::getSubtotal)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        total = total.subtract(issuedCreditNotes(period.getPeriodStart(), period.getPeriodEnd()).stream()
                .map(CreditNote::getSubtotal)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        for (GeneralJournal journal : journalService.getJournalsByDateRange(
                period.getPeriodStart(), period.getPeriodEnd())) {
            if (journal.getStatus() != JournalStatus.POSTED || !journalService.isDirectlyEntered(journal)) {
                continue;
            }
            for (JournalEntry entry : journal.getEntries()) {
                if (entry.getAccount() == null
                        || entry.getAccount().getAccountType() != AccountType.REVENUE) {
                    continue;
                }
                BigDecimal debit = zeroIfNull(entry.getDebit());
                BigDecimal credit = zeroIfNull(entry.getCredit());
                total = total.add(credit.subtract(debit));
            }
        }
        return total;
    }

    private List<TaxItem> taxItemsFor(
            TaxCode taxCode, List<TaxItem> fallbackItems, TaxAgency agency, boolean sales) {
        List<TaxItem> groupItems = taxCode == null
                ? List.of()
                : taxItemsForGroup(taxCode, sales).stream()
                        .filter(item -> item.getAgency() != null
                                && java.util.Objects.equals(item.getAgency().getId(), agency.getId()))
                        .toList();
        return groupItems.isEmpty() ? fallbackItems : groupItems;
    }

    private List<TaxItem> taxItemsForGroup(TaxCode taxCode, boolean sales) {
        TaxGroup group = sales ? taxCode.getSalesTaxGroup() : taxCode.getPurchaseTaxGroup();
        return group == null ? List.of() : group.getTaxItems();
    }

    private Map<String, TaxCode> taxCodesByCode() {
        Map<String, TaxCode> taxCodes = new HashMap<>();
        for (TaxCode taxCode : taxCodeService.getAllCodes()) {
            taxCodes.put(taxCode.getCode(), taxCode);
        }
        return taxCodes;
    }

    private Map<String, BigDecimal> creditCardChargeTaxComponents(CreditCardCharge charge) {
        TaxRegime regime = billService.getRegimes().stream()
                .filter(candidate -> candidate.code().equals(charge.getTaxRegime()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Unsupported credit card tax regime: " + charge.getTaxRegime()));
        BigDecimal net = zeroIfNull(charge.getNetAmount());
        Map<String, BigDecimal> components = new LinkedHashMap<>();
        components.put("GST", net.multiply(regime.gstRate()).setScale(2, RoundingMode.HALF_UP));
        components.put("HST", net.multiply(regime.hstRate()).setScale(2, RoundingMode.HALF_UP));
        components.put("QST", net.multiply(regime.qstRate()).setScale(2, RoundingMode.HALF_UP));
        BigDecimal calculated = components.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal adjustment = zeroIfNull(charge.getTaxAmount()).subtract(calculated);
        if (components.get("HST").signum() > 0) {
            components.compute("HST", (key, amount) -> amount.add(adjustment));
        } else if (components.get("QST").signum() > 0) {
            components.compute("QST", (key, amount) -> amount.add(adjustment));
        } else if (components.get("GST").signum() > 0) {
            components.compute("GST", (key, amount) -> amount.add(adjustment));
        }
        return components;
    }

    private BigDecimal creditCardChargeTaxContribution(CreditCardCharge charge, TaxAgency agency) {
        BigDecimal snapshot = snapshotTaxContribution(charge.getTaxLines(), agency, false);
        if (snapshot != null) {
            return snapshot;
        }
        return creditCardChargeTaxComponents(charge).entrySet().stream()
                .filter(component -> componentApplies(agency.getCode(), component.getKey()))
                .map(Map.Entry::getValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<ChequeTaxContribution> chequeTaxContributions(
            ChequeExpense expense, Map<String, TaxCode> taxCodesByCode, TaxAgency agency) {
        TaxCode taxCode = taxCodesByCode.get(expense.getTax());
        if (taxCode == null || taxCode.getPurchaseTaxGroup() == null
                || taxCode.getPurchaseTaxGroup().getTaxItems() == null) {
            return List.of();
        }
        List<ChequeTaxContribution> contributions = new ArrayList<>();
        for (TaxItem item : taxCode.getPurchaseTaxGroup().getTaxItems()) {
            if (Boolean.FALSE.equals(item.getForPurchases())
                    || item.getAgency() == null
                    || !java.util.Objects.equals(item.getAgency().getId(), agency.getId())) {
                continue;
            }
            BigDecimal amount = expense.getAmount().multiply(item.getRate()).setScale(2, RoundingMode.HALF_UP);
            if (amount.signum() > 0) {
                contributions.add(new ChequeTaxContribution(item, amount));
            }
        }
        return contributions;
    }

    private BigDecimal chequeTaxContribution(WrittenCheque cheque, TaxAgency agency) {
        if (cheque.getExpenses().stream().anyMatch(expense -> !expense.getTaxLines().isEmpty())) {
            return cheque.getExpenses().stream()
                    .flatMap(expense -> expense.getTaxLines().stream())
                    .filter(line -> snapshotBelongsToAgency(line, agency))
                    .filter(line -> !line.isSalesTax() && hasConfiguredItcAccount(line))
                    .map(TaxDocumentLine::getTaxAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        Map<String, TaxCode> taxCodes = taxCodesByCode();
        return cheque.getExpenses().stream()
                .flatMap(expense -> chequeTaxContributions(expense, taxCodes, agency).stream())
                .map(ChequeTaxContribution::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private boolean isIssuedCheque(WrittenCheque cheque) {
        return cheque.getStatus() == WrittenChequeStatus.ISSUED
                || cheque.getStatus() == WrittenChequeStatus.CLEARED;
    }

    private void addDocumentReturnLines(Map<ReturnLineKey, BigDecimal> totals,
                                        String type,
                                        TaxAgency agency,
                                        List<TaxItem> sourceItems,
                                        boolean sales,
                                        BigDecimal subtotal,
                                        BigDecimal gst,
                                        BigDecimal hst,
                                        BigDecimal qst) {
        Map<String, BigDecimal> amounts = new LinkedHashMap<>();
        amounts.put("GST", zeroIfNull(gst));
        amounts.put("HST", zeroIfNull(hst));
        amounts.put("QST", zeroIfNull(qst));
        for (Map.Entry<String, BigDecimal> component : amounts.entrySet()) {
            if (!componentApplies(agency.getCode(), component.getKey())
                    || component.getValue().compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            List<TaxItem> componentItems = sourceItems.stream()
                    .filter(item -> item.getAgency() != null
                            && item.getAgency().getId().equals(agency.getId()))
                    .filter(item -> sales
                            ? Boolean.TRUE.equals(item.getForSales())
                            : Boolean.TRUE.equals(item.getForPurchases()))
                    .filter(item -> component.getKey().equals(taxComponent(item)))
                    .toList();
            addComponentReturnLines(totals, type, component.getValue(), subtotal, componentItems, sales);
        }
    }

    private void addSnapshotReturnLines(
            Map<ReturnLineKey, BigDecimal> totals,
            String type,
            List<TaxDocumentLine> taxLines,
            TaxAgency agency,
            boolean creditNote) {
        BigDecimal sign = creditNote ? BigDecimal.ONE.negate() : BigDecimal.ONE;
        for (TaxDocumentLine taxLine : taxLines) {
            if (!snapshotBelongsToAgency(taxLine, agency)) {
                continue;
            }
            if (!taxLine.isSalesTax() && !hasConfiguredItcAccount(taxLine)) {
                continue;
            }
            String returnLine = taxLine.isSalesTax()
                    ? taxLine.getSalesReturnLine() : taxLine.getPurchaseReturnLine();
            addReturnLineAmount(totals, type, returnLine, taxLine.getTaxAmount().multiply(sign));
        }
    }

    private BigDecimal snapshotTaxContribution(
            List<TaxDocumentLine> taxLines, TaxAgency agency, boolean sales) {
        if (taxLines == null || taxLines.isEmpty()) {
            return null;
        }
        return taxLines.stream()
                .filter(line -> snapshotBelongsToAgency(line, agency))
                .filter(line -> line.isSalesTax() == sales)
                .filter(line -> sales || hasConfiguredItcAccount(line))
                .map(TaxDocumentLine::getTaxAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal supplierCreditTaxContribution(SupplierCreditNote note, TaxAgency agency) {
        return note.getTaxLines().stream()
                .filter(line -> supplierCreditTaxBelongsToAgency(line, agency))
                .filter(this::hasConfiguredSupplierItcAccount)
                .map(SupplierCreditTaxLine::getTaxAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private boolean supplierCreditTaxBelongsToAgency(SupplierCreditTaxLine line, TaxAgency agency) {
        if (java.util.Objects.equals(line.getAgencyCode(), agency.getCode())) {
            return true;
        }
        TaxItem item = line.getTaxItem();
        return item != null && item.getAgency() != null
                && java.util.Objects.equals(item.getAgency().getId(), agency.getId());
    }

    private boolean hasConfiguredSupplierItcAccount(SupplierCreditTaxLine line) {
        return line.getItcAccountNumber() != null && !line.getItcAccountNumber().isBlank();
    }

    private void addSupplierCreditItcs(ItcComponents components, SupplierCreditNote note, TaxAgency agency) {
        for (SupplierCreditTaxLine taxLine : note.getTaxLines()) {
            if (!supplierCreditTaxBelongsToAgency(taxLine, agency)
                    || !hasConfiguredSupplierItcAccount(taxLine)) {
                continue;
            }
            components.addJournalItc(
                    lookupAccount(taxLine.getItcAccountNumber(), "Tax ITC account not found"),
                    taxLine.getTaxAmount().negate());
        }
    }

    private List<SupplierCreditNote> supplierCredits(LocalDate start, LocalDate end) {
        return supplierCreditNoteRepository
                .findByCompanyIdAndStatusAndCreditDateBetweenOrderByCreditDateDescIdDesc(
                        companyContext.requireCompanyId(), SupplierCreditStatus.ISSUED, start, end);
    }

    private boolean hasConfiguredItcAccount(TaxDocumentLine taxLine) {
        return taxLine.getItcAccountNumber() != null && !taxLine.getItcAccountNumber().isBlank();
    }

    private boolean snapshotBelongsToAgency(TaxDocumentLine taxLine, TaxAgency agency) {
        if (java.util.Objects.equals(taxLine.getAgencyCode(), agency.getCode())) {
            return true;
        }
        TaxItem taxItem = taxLine.getTaxItem();
        return taxItem != null && taxItem.getAgency() != null
                && java.util.Objects.equals(taxItem.getAgency().getId(), agency.getId());
    }

    private void addComponentReturnLines(Map<ReturnLineKey, BigDecimal> totals,
                                         String type,
                                         BigDecimal componentAmount,
                                         BigDecimal subtotal,
                                         List<TaxItem> items,
                                         boolean sales) {
        for (ReturnLineAllocation allocation : returnLineAllocations(
                componentAmount, subtotal, items, sales)) {
            addReturnLineAmount(totals, type, allocation.returnLine(), allocation.amount());
        }
    }

    private List<ReturnLineAllocation> returnLineAllocations(
            BigDecimal componentAmount, BigDecimal subtotal, List<TaxItem> items, boolean sales) {
        if (items.isEmpty()) {
            return List.of(new ReturnLineAllocation(null, componentAmount, ""));
        }

        List<BigDecimal> calculatedAmounts = new ArrayList<>();
        BigDecimal calculatedTotal = BigDecimal.ZERO;
        if (subtotal != null) {
            for (TaxItem item : items) {
                BigDecimal amount = subtotal.multiply(item.getRate()).setScale(2, RoundingMode.HALF_UP);
                calculatedAmounts.add(amount);
                calculatedTotal = calculatedTotal.add(amount);
            }
        }
        if (subtotal != null && calculatedTotal.compareTo(componentAmount) == 0) {
            List<ReturnLineAllocation> allocations = new ArrayList<>();
            for (int index = 0; index < items.size(); index++) {
                TaxItem item = items.get(index);
                allocations.add(new ReturnLineAllocation(
                        normalizeReturnLine(sales ? item.getSalesReturnLine() : item.getPurchaseReturnLine()),
                        calculatedAmounts.get(index), taxItemLabel(item)));
            }
            return allocations;
        }

        Set<String> configuredLines = items.stream()
                .map(item -> sales ? item.getSalesReturnLine() : item.getPurchaseReturnLine())
                .filter(line -> line != null && !line.isBlank())
                .map(String::trim)
                .collect(java.util.stream.Collectors.toSet());
        boolean allMapped = items.stream()
                .allMatch(item -> {
                    String line = sales ? item.getSalesReturnLine() : item.getPurchaseReturnLine();
                    return line != null && !line.isBlank();
                });
        if (allMapped && configuredLines.size() == 1) {
            return List.of(new ReturnLineAllocation(configuredLines.iterator().next(), componentAmount,
                    items.stream().map(this::taxItemLabel)
                            .collect(java.util.stream.Collectors.joining(", "))));
        }
        return List.of(new ReturnLineAllocation(null, componentAmount,
                items.stream().map(this::taxItemLabel)
                        .collect(java.util.stream.Collectors.joining(", "))));
    }

    private String normalizeReturnLine(String returnLine) {
        return returnLine == null || returnLine.isBlank() ? null : returnLine.trim();
    }

    private String taxItemLabel(TaxItem item) {
        return item.getCode() + " — " + item.getName();
    }

    private void addReturnLineAmount(Map<ReturnLineKey, BigDecimal> totals,
                                     String type,
                                     String returnLine,
                                     BigDecimal amount) {
        String normalizedLine = returnLine == null || returnLine.isBlank() ? null : returnLine.trim();
        ReturnLineKey key = new ReturnLineKey(type, normalizedLine);
        totals.merge(key, amount, BigDecimal::add);
    }

    private BigDecimal zeroIfNull(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    private boolean componentApplies(String agencyCode, String component) {
        return switch (agencyCode) {
            case CRA_CODE -> component.equals("GST") || component.equals("HST");
            case RQ_CODE -> component.equals("QST");
            case MRQ2013_CODE -> component.equals("GST") || component.equals("QST");
            default -> false;
        };
    }

    private String taxComponent(TaxItem item) {
        String code = item.getCode().toUpperCase(Locale.ROOT);
        if (code.contains("HST") || code.contains("TVH")) return "HST";
        if (code.contains("TPS") || code.contains("GST")) return "GST";
        if (code.contains("TVQ") || code.contains("QST")) return "QST";
        return null;
    }

    private record ReturnLineKey(String type, String returnLine) {
    }

    private record ReturnLineAllocation(String returnLine, BigDecimal amount, String taxItems) {
    }

    private record CalculationComponent(String line, boolean subtract) {
    }

    private BigDecimal billTaxContribution(Bill bill, TaxAgency agency) {
        BigDecimal snapshot = snapshotTaxContribution(bill.getTaxLines(), agency, false);
        if (snapshot != null) {
            return snapshot;
        }
        BigDecimal gst = bill.getGstAmount() == null ? BigDecimal.ZERO : bill.getGstAmount();
        BigDecimal hst = bill.getHstAmount() == null ? BigDecimal.ZERO : bill.getHstAmount();
        BigDecimal qst = bill.getQstAmount() == null ? BigDecimal.ZERO : bill.getQstAmount();
        return switch (agency.getCode()) {
            case CRA_CODE -> gst.add(hst);
            case RQ_CODE -> qst;
            case MRQ2013_CODE -> gst.add(qst);
            default -> BigDecimal.ZERO;
        };
    }

    /**
     * Sums tax collected for an agency by aggregating the relevant invoice fields in the period.
     * CRA collects TPS (gstAmount) and HST (hstAmount); Revenu Quebec collects TVQ (qstAmount).
     */
    public BigDecimal sumTaxCollected(TaxAgency agency, LocalDate start, LocalDate end) {
        companyContext.requireCurrentCompany(agency);
        List<Invoice> invoices = invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                companyContext.requireCompanyId(), start, end);
        BigDecimal sum = BigDecimal.ZERO;
        for (Invoice inv : invoices) {
            if (!isIssuedInvoice(inv)) continue;
            sum = sum.add(taxContribution(inv, agency));
        }
        for (CreditNote note : issuedCreditNotes(start, end)) {
            BigDecimal contribution = snapshotTaxContribution(note.getTaxLines(), agency, true);
            if (contribution == null) {
                contribution = taxContribution(note.getGstAmount(), note.getHstAmount(),
                        note.getQstAmount(), agency);
            }
            sum = sum.subtract(contribution);
        }
        return sum.add(sumJournalTaxContributions(agency, start, end, false));
    }

    private BigDecimal taxContribution(Invoice inv, TaxAgency agency) {
        BigDecimal snapshot = snapshotTaxContribution(inv.getTaxLines(), agency, true);
        if (snapshot != null) {
            return snapshot;
        }
        return taxContribution(inv.getGstAmount(), inv.getHstAmount(), inv.getQstAmount(), agency);
    }

    private BigDecimal taxContribution(BigDecimal gstAmount, BigDecimal hstAmount,
                                       BigDecimal qstAmount, TaxAgency agency) {
        BigDecimal gst = zeroIfNull(gstAmount);
        BigDecimal hst = zeroIfNull(hstAmount);
        BigDecimal qst = zeroIfNull(qstAmount);
        return switch (agency.getCode()) {
            case CRA_CODE -> gst.add(hst);
            case RQ_CODE -> qst;
            case MRQ2013_CODE -> gst.add(qst);
            default -> BigDecimal.ZERO;
        };
    }

    private List<CreditNote> issuedCreditNotes(LocalDate start, LocalDate end) {
        return creditNoteRepository.findByCompanyIdAndStatusAndCreditNoteDateBetweenOrderByCreditNoteDateDescIdDesc(
                companyContext.requireCompanyId(), CreditNoteStatus.ISSUED, start, end);
    }

    /**
     * Sums the Input Tax Credits (CTI/RTI) for an agency from the purchase invoices (bills)
     * of the period. CRA recovers TPS + HST paid; Revenu Quebec recovers TVQ paid.
     */
    public BigDecimal sumItc(TaxAgency agency, LocalDate start, LocalDate end) {
        ItcComponents c = itcComponents(agency, start, end);
        return c.total();
    }

    private ItcComponents itcComponents(TaxAgency agency, LocalDate start, LocalDate end) {
        companyContext.requireCurrentCompany(agency);
        ItcComponents c = new ItcComponents();
        for (Bill bill : billRepository.findByCompanyIdAndBillDateBetweenOrderByBillDateDesc(
                companyContext.requireCompanyId(), start, end)) {
            if (bill.getStatus() == BillStatus.CANCELLED || bill.getStatus() == BillStatus.DRAFT) continue;
            if (!bill.getTaxLines().isEmpty()) {
                addSnapshotItcs(c, bill.getTaxLines(), agency);
            } else {
                BigDecimal gst = bill.getGstAmount() == null ? BigDecimal.ZERO : bill.getGstAmount();
                BigDecimal hst = bill.getHstAmount() == null ? BigDecimal.ZERO : bill.getHstAmount();
                BigDecimal qst = bill.getQstAmount() == null ? BigDecimal.ZERO : bill.getQstAmount();
                switch (agency.getCode()) {
                    case CRA_CODE -> { c.tps = c.tps.add(gst); c.hst = c.hst.add(hst); }
                    case RQ_CODE -> c.tvq = c.tvq.add(qst);
                    case MRQ2013_CODE -> { c.tps = c.tps.add(gst); c.tvq = c.tvq.add(qst); }
                    default -> { /* no ITC for this agency */ }
                }
            }
        }
        for (SupplierCreditNote note : supplierCredits(start, end)) {
            addSupplierCreditItcs(c, note, agency);
        }
        for (CreditCardCharge charge : creditCardChargeRepository
                .findByCompanyIdAndChargeDateBetweenOrderByChargeDateDescIdDesc(
                        companyContext.requireCompanyId(), start, end)) {
            if (charge.getStatus() != CreditCardChargeStatus.POSTED) {
                continue;
            }
            if (!charge.getTaxLines().isEmpty()) {
                addSnapshotItcs(c, charge.getTaxLines(), agency);
            } else {
                for (Map.Entry<String, BigDecimal> component : creditCardChargeTaxComponents(charge).entrySet()) {
                    if (component.getValue().signum() > 0
                            && componentApplies(agency.getCode(), component.getKey())) {
                        c.addJournalItc(lookupAccount(creditCardTaxAccountNumber(component.getKey()),
                                "Credit card ITC account not seeded"), component.getValue());
                    }
                }
            }
        }
        Map<String, TaxCode> taxCodesByCode = taxCodesByCode();
        for (WrittenCheque cheque : chequeRepository
                .findByCompanyIdAndChequeDateBetweenOrderByChequeDateDescIdDesc(
                        companyContext.requireCompanyId(), start, end)) {
            if (!isIssuedCheque(cheque)) {
                continue;
            }
            for (ChequeExpense expense : cheque.getExpenses()) {
                if (!expense.getTaxLines().isEmpty()) {
                    addSnapshotItcs(c, expense.getTaxLines(), agency);
                    continue;
                }
                for (ChequeTaxContribution contribution : chequeTaxContributions(
                        expense, taxCodesByCode, agency)) {
                    ChartOfAccount account = contribution.item().getItcAccount();
                    if (account != null) {
                        c.addJournalItc(account, contribution.amount());
                    }
                }
            }
        }
        for (JournalTaxContribution contribution : journalTaxContributions(agency, start, end, true)) {
            TaxItem item = contribution.entry().getTaxItem();
            ChartOfAccount itcAccount = item.getItcAccount();
            if (itcAccount == null) {
                continue;
            }
            c.addJournalItc(itcAccount, contribution.amount());
        }
        return c;
    }

    private void addSnapshotItcs(
            ItcComponents components, List<TaxDocumentLine> taxLines, TaxAgency agency) {
        taxLines.stream()
                .filter(line -> snapshotBelongsToAgency(line, agency))
                .filter(line -> !line.isSalesTax() && hasConfiguredItcAccount(line))
                .forEach(line -> components.addJournalItc(
                        lookupAccount(line.getItcAccountNumber(), "Tax ITC account not found"),
                        line.getTaxAmount()));
    }

    private List<TaxContributionDTO> journalTaxDetails(TaxAgency agency, LocalDate start,
                                                        LocalDate end, boolean purchases) {
        List<TaxContributionDTO> details = new ArrayList<>();
        for (JournalTaxContribution contribution : journalTaxContributions(agency, start, end, purchases)) {
            JournalEntry entry = contribution.entry();
            GeneralJournal journal = entry.getJournal();
            details.add(new TaxContributionDTO(
                    journal.getId(),
                    "JOURNAL",
                    journal.getJournalNumber() + " / " + entry.getLineNumber(),
                    journal.getJournalDate(),
                    entryPartyName(entry),
                    contribution.amount()
            ));
        }
        return details;
    }

    private BigDecimal sumJournalTaxContributions(TaxAgency agency, LocalDate start,
                                                    LocalDate end, boolean purchases) {
        return journalTaxContributions(agency, start, end, purchases).stream()
                .map(JournalTaxContribution::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<JournalTaxContribution> journalTaxContributions(
            TaxAgency agency, LocalDate start, LocalDate end, boolean purchases) {
        List<JournalTaxContribution> contributions = new ArrayList<>();
        for (GeneralJournal journal : journalService.getJournalsByDateRange(start, end)) {
            if (journal.getStatus() != JournalStatus.POSTED && journal.getStatus() != JournalStatus.REVERSED) {
                continue;
            }
            if (!isManualJournalOrItsReversal(journal)) {
                continue;
            }
            for (JournalEntry entry : journal.getEntries()) {
                TaxItem item = entry.getTaxItem();
                Long agencyId = entry.getTaxAgencySnapshotId() != null
                        ? entry.getTaxAgencySnapshotId()
                        : item == null || item.getAgency() == null ? null : item.getAgency().getId();
                if (entry.getAccount() == null
                        || !java.util.Objects.equals(agencyId, agency.getId())
                        || isPurchaseTaxEntry(entry, item) != purchases) {
                    continue;
                }
                Boolean snapshotSupport = purchases
                        ? entry.getTaxForPurchasesSnapshot()
                        : entry.getTaxForSalesSnapshot();
                boolean supported = snapshotSupport != null
                        ? snapshotSupport
                        : item != null && (purchases ? Boolean.TRUE.equals(item.getForPurchases())
                        : Boolean.TRUE.equals(item.getForSales()));
                if (!supported) {
                    continue;
                }

                BigDecimal debit = entry.getDebit() == null ? BigDecimal.ZERO : entry.getDebit();
                BigDecimal credit = entry.getCredit() == null ? BigDecimal.ZERO : entry.getCredit();
                BigDecimal taxableBase = purchases ? debit.subtract(credit) : credit.subtract(debit);
                Long snapshotTaxAccountId = purchases
                        ? entry.getTaxItcAccountSnapshotId()
                        : entry.getTaxPayableAccountSnapshotId();
                ChartOfAccount taxAccount = item == null ? null
                        : purchases ? item.getItcAccount() : item.getPayableAccount();
                Long taxAccountId = snapshotTaxAccountId != null
                        ? snapshotTaxAccountId : taxAccount == null ? null : taxAccount.getId();
                boolean amountIsAlreadyTax = taxAccountId != null
                        && entry.getAccount().getId() != null
                        && java.util.Objects.equals(taxAccountId, entry.getAccount().getId());
                BigDecimal rate = entry.getTaxRateSnapshot() != null
                        ? entry.getTaxRateSnapshot() : item == null ? null : item.getRate();
                if (!amountIsAlreadyTax && rate == null) {
                    continue;
                }
                BigDecimal amount = amountIsAlreadyTax
                        ? taxableBase
                        : taxableBase.multiply(rate).setScale(2, RoundingMode.HALF_UP);
                if (amount.compareTo(BigDecimal.ZERO) != 0) {
                    contributions.add(new JournalTaxContribution(entry, amount));
                }
            }
        }
        return contributions;
    }

    private boolean isPurchaseTaxEntry(JournalEntry entry, TaxItem item) {
        if (entry.getCustomer() != null) {
            return false;
        }
        if (entry.getVendor() != null) {
            return true;
        }
        if (item == null) {
            return entry.getAccount().getAccountType() != AccountType.REVENUE;
        }
        boolean forSales = entry.getTaxForSalesSnapshot() != null
                ? entry.getTaxForSalesSnapshot() : Boolean.TRUE.equals(item.getForSales());
        boolean forPurchases = entry.getTaxForPurchasesSnapshot() != null
                ? entry.getTaxForPurchasesSnapshot() : Boolean.TRUE.equals(item.getForPurchases());
        if (forSales != forPurchases) {
            return forPurchases;
        }
        return entry.getAccount().getAccountType() != AccountType.REVENUE;
    }

    private boolean isManualJournalOrItsReversal(GeneralJournal journal) {
        String reference = journal.getReference();
        if (reference == null || reference.isBlank()) {
            return true;
        }
        if (journalService.isDirectlyEntered(journal)) {
            return true;
        }
        String prefix = "Reversal of ";
        if (reference == null || !reference.regionMatches(true, 0, prefix, 0, prefix.length())) {
            return false;
        }
        String originalNumber = reference.substring(prefix.length());
        return journalService.getJournalByNumber(originalNumber)
                .map(journalService::isDirectlyEntered)
                .orElse(false);
    }

    private String salesReturnLine(JournalEntry entry) {
        return entry.getTaxSalesReturnLineSnapshot() != null
                ? entry.getTaxSalesReturnLineSnapshot()
                : entry.getTaxItem() == null ? null : entry.getTaxItem().getSalesReturnLine();
    }

    private String purchaseReturnLine(JournalEntry entry) {
        return entry.getTaxPurchaseReturnLineSnapshot() != null
                ? entry.getTaxPurchaseReturnLineSnapshot()
                : entry.getTaxItem() == null ? null : entry.getTaxItem().getPurchaseReturnLine();
    }

    private String entryPartyName(JournalEntry entry) {
        if (entry.getCustomer() != null) return entry.getCustomer().getBusinessName();
        if (entry.getVendor() != null) return entry.getVendor().getBusinessName();
        if (entry.getTaxAgency() != null) return entry.getTaxAgency().getName();
        return entry.getAccount().getAccountName();
    }

    private String creditCardTaxAccountNumber(String component) {
        return switch (component) {
            case "GST" -> "1300";
            case "HST" -> "1320";
            case "QST" -> "1310";
            default -> throw new IllegalArgumentException("Unsupported credit card tax component: " + component);
        };
    }

    private static class ItcComponents {
        BigDecimal tps = BigDecimal.ZERO;
        BigDecimal hst = BigDecimal.ZERO;
        BigDecimal tvq = BigDecimal.ZERO;
        final Map<Long, ItcAccountAmount> journalAmounts = new LinkedHashMap<>();

        void addJournalItc(ChartOfAccount account, BigDecimal amount) {
            journalAmounts.merge(account.getId(), new ItcAccountAmount(account, amount),
                    (existing, added) -> new ItcAccountAmount(
                            existing.account(), existing.amount().add(added.amount())));
        }

        BigDecimal total() {
            BigDecimal total = tps.add(hst).add(tvq);
            for (ItcAccountAmount amount : journalAmounts.values()) {
                total = total.add(amount.amount());
            }
            return total;
        }
    }

    private record ItcAccountAmount(ChartOfAccount account, BigDecimal amount) {
    }

    private record ConfiguredAgencyItcBalances(
            Map<Long, ItcAccountAmount> byPayableAccount,
            Map<Long, ItcAccountAmount> byItcAccount) {
    }

    private record JournalTaxContribution(JournalEntry entry, BigDecimal amount) {
    }

    private record ChequeTaxContribution(TaxItem item, BigDecimal amount) {
    }

    private GeneralJournal buildItcAdjustmentJournal(
            TaxFilingPeriod period, List<TaxReturnRowDTO> returnRows) {
        if (!Set.of(CRA_CODE, RQ_CODE, MRQ2013_CODE).contains(period.getAgency().getCode())) {
            return buildConfiguredAgencyAdjustmentJournal(period);
        }
        ItcComponents c = itcComponents(period.getAgency(), period.getPeriodStart(), period.getPeriodEnd());
        BigDecimal total = c.total();
        boolean legacyCombinedAgency = MRQ2013_CODE.equals(period.getAgency().getCode());
        BigDecimal gstCollected = returnAmount(returnRows, "103").add(returnAmount(returnRows, "104"));
        BigDecimal qstCollected = returnAmount(returnRows, "203").add(returnAmount(returnRows, "204"));
        BigDecimal totalCollected = gstCollected.add(qstCollected);
        if (total.compareTo(BigDecimal.ZERO) == 0
                && (!legacyCombinedAgency || totalCollected.compareTo(BigDecimal.ZERO) == 0)) {
            return null; // nothing to clear
        }

        ChartOfAccount payable = lookupPayableAccount(period.getAgency());

        GeneralJournal jl = new GeneralJournal();
        jl.setJournalDate(LocalDate.now());
        jl.setNarrative("Sales tax return settlement for " + period.getAgency().getCode()
            + " filing " + period.getPeriodStart() + " to " + period.getPeriodEnd());
        jl.setReference("TAX-FILING-" + period.getId());

        List<JournalEntry> entries = new ArrayList<>();
        int line = 1;

        if (legacyCombinedAgency) {
            ChartOfAccount gstPayable = lookupAccount("2310", "TPS Payable account (2310) not seeded");
            ChartOfAccount qstPayable = lookupAccount("2320", "TVQ Payable account (2320) not seeded");
            line = addSignedJournalEntry(entries, gstPayable, gstCollected,
                    "Reclassify GST/HST collected for combined return", line);
            line = addSignedJournalEntry(entries, qstPayable, qstCollected,
                    "Reclassify QST collected for combined return", line);
            line = addSignedJournalEntry(entries, payable, totalCollected.negate(),
                    "Combined sales tax collected", line);
        }
        line = addSignedJournalEntry(entries, payable, total, "ITC/ITR claimed for period", line);

        Map<Long, ItcAccountAmount> accountsToClear = new LinkedHashMap<>();
        if (legacyCombinedAgency) {
            BigDecimal legacyAmount = c.tps.add(c.hst).add(c.tvq);
            if (legacyAmount.compareTo(BigDecimal.ZERO) != 0) {
                addItcAmount(accountsToClear,
                        lookupAccount("1330", "Compte TPS/TVH/TVQ_2013 non semé"), legacyAmount);
            }
        } else {
            if (c.tps.compareTo(BigDecimal.ZERO) != 0) addItcAmount(accountsToClear,
                    lookupAccount("1300", "TPS à recevoir (CTI) non semé"), c.tps);
            if (c.hst.compareTo(BigDecimal.ZERO) != 0) addItcAmount(accountsToClear,
                    lookupAccount("1320", "HST à recevoir (CTI) non semé"), c.hst);
            if (c.tvq.compareTo(BigDecimal.ZERO) != 0) addItcAmount(accountsToClear,
                    lookupAccount("1310", "TVQ à recevoir (RTI) non semé"), c.tvq);
        }
        for (ItcAccountAmount amount : c.journalAmounts.values()) {
            addItcAmount(accountsToClear, amount.account(), amount.amount());
        }
        for (ItcAccountAmount amount : accountsToClear.values()) {
            if (amount.amount().compareTo(BigDecimal.ZERO) == 0) continue;
            line = addSignedJournalEntry(entries, amount.account(), amount.amount().negate(),
                    "ITC/ITR claimed for period", line);
        }

        validateFilingJournalAccounts(entries);
        jl.setEntries(entries);
        return jl;
    }

    private GeneralJournal buildConfiguredAgencyAdjustmentJournal(TaxFilingPeriod period) {
        TaxAgency agency = period.getAgency();
        ConfiguredAgencyItcBalances itcs = configuredAgencyItcBalances(
                agency, period.getPeriodStart(), period.getPeriodEnd());
        BigDecimal mappedItcs = itcs.byPayableAccount().values().stream()
                .map(ItcAccountAmount::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalItcs = sumItc(agency, period.getPeriodStart(), period.getPeriodEnd());
        if (mappedItcs.compareTo(totalItcs) != 0) {
            throw new IllegalStateException(
                    "Configured ITC accounts do not reconcile to the tax credits for " + agency.getCode());
        }

        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(LocalDate.now());
        journal.setNarrative("Sales tax return settlement for " + agency.getCode()
                + " filing " + period.getPeriodStart() + " to " + period.getPeriodEnd());
        journal.setReference("TAX-FILING-" + period.getId());

        List<JournalEntry> entries = new ArrayList<>();
        int line = 1;
        for (ItcAccountAmount amount : itcs.byPayableAccount().values()) {
            line = addSignedJournalEntry(entries, amount.account(), amount.amount(),
                    "ITC/ITR claimed for " + agency.getCode(), line);
        }
        for (ItcAccountAmount amount : itcs.byItcAccount().values()) {
            validateConfiguredTaxAccount(amount.account(), AccountType.ASSET, "ITC");
            line = addSignedJournalEntry(entries, amount.account(), amount.amount().negate(),
                    "ITC/ITR claimed for period", line);
        }
        if (entries.isEmpty()) {
            return null;
        }
        validateFilingJournalAccounts(entries);
        journal.setEntries(entries);
        return journal;
    }

    private ConfiguredAgencyItcBalances configuredAgencyItcBalances(
            TaxAgency agency, LocalDate start, LocalDate end) {
        Map<Long, ItcAccountAmount> byPayableAccount = new LinkedHashMap<>();
        Map<Long, ItcAccountAmount> byItcAccount = new LinkedHashMap<>();
        for (Bill bill : billRepository.findByCompanyIdAndBillDateBetweenOrderByBillDateDesc(
                companyContext.requireCompanyId(), start, end)) {
            if (bill.getStatus() != BillStatus.CANCELLED && bill.getStatus() != BillStatus.DRAFT) {
                addConfiguredAgencyItcs(byPayableAccount, byItcAccount, bill.getTaxLines(), agency);
            }
        }
        for (SupplierCreditNote note : supplierCredits(start, end)) {
            for (SupplierCreditTaxLine taxLine : note.getTaxLines()) {
                if (!supplierCreditTaxBelongsToAgency(taxLine, agency)
                        || !hasConfiguredSupplierItcAccount(taxLine)) {
                    continue;
                }
                ChartOfAccount payable = configuredTaxAccount(
                        taxLine.getPayableAccountNumber(),
                        taxLine.getTaxItem() == null ? null : taxLine.getTaxItem().getPayableAccount(),
                        "Tax payable account not found");
                ChartOfAccount itc = configuredTaxAccount(
                        taxLine.getItcAccountNumber(),
                        taxLine.getTaxItem() == null ? null : taxLine.getTaxItem().getItcAccount(),
                        "Tax ITC account not found");
                addConfiguredAgencyItc(byPayableAccount, byItcAccount, payable, itc,
                        taxLine.getTaxAmount().negate());
            }
        }
        for (CreditCardCharge charge : creditCardChargeRepository
                .findByCompanyIdAndChargeDateBetweenOrderByChargeDateDescIdDesc(
                        companyContext.requireCompanyId(), start, end)) {
            if (charge.getStatus() == CreditCardChargeStatus.POSTED) {
                addConfiguredAgencyItcs(byPayableAccount, byItcAccount, charge.getTaxLines(), agency);
            }
        }
        for (WrittenCheque cheque : chequeRepository
                .findByCompanyIdAndChequeDateBetweenOrderByChequeDateDescIdDesc(
                        companyContext.requireCompanyId(), start, end)) {
            if (isIssuedCheque(cheque)) {
                for (ChequeExpense expense : cheque.getExpenses()) {
                    addConfiguredAgencyItcs(byPayableAccount, byItcAccount,
                            expense.getTaxLines(), agency);
                }
            }
        }
        for (JournalTaxContribution contribution : journalTaxContributions(agency, start, end, true)) {
            TaxItem item = contribution.entry().getTaxItem();
            if (item.getItcAccount() == null) {
                continue;
            }
            addConfiguredAgencyItc(byPayableAccount, byItcAccount,
                    item.getPayableAccount(), item.getItcAccount(), contribution.amount());
        }
        return new ConfiguredAgencyItcBalances(byPayableAccount, byItcAccount);
    }

    private void addConfiguredAgencyItcs(
            Map<Long, ItcAccountAmount> byPayableAccount,
            Map<Long, ItcAccountAmount> byItcAccount,
            List<TaxDocumentLine> taxLines,
            TaxAgency agency) {
        for (TaxDocumentLine taxLine : taxLines) {
            if (taxLine.isSalesTax() || !hasConfiguredItcAccount(taxLine)
                    || !snapshotBelongsToAgency(taxLine, agency)) {
                continue;
            }
            ChartOfAccount payable = configuredTaxAccount(
                    taxLine.getPayableAccountNumber(),
                    taxLine.getTaxItem() == null ? null : taxLine.getTaxItem().getPayableAccount(),
                    "Tax payable account not found");
            ChartOfAccount itc = configuredTaxAccount(
                    taxLine.getItcAccountNumber(),
                    taxLine.getTaxItem() == null ? null : taxLine.getTaxItem().getItcAccount(),
                    "Tax ITC account not found");
            addConfiguredAgencyItc(byPayableAccount, byItcAccount, payable, itc, taxLine.getTaxAmount());
        }
    }

    private void addConfiguredAgencyItc(
            Map<Long, ItcAccountAmount> byPayableAccount,
            Map<Long, ItcAccountAmount> byItcAccount,
            ChartOfAccount payable,
            ChartOfAccount itc,
            BigDecimal amount) {
        addConfiguredTaxAmount(byPayableAccount, payable, amount, AccountType.LIABILITY, "tax payable");
        addConfiguredTaxAmount(byItcAccount, itc, amount, AccountType.ASSET, "ITC");
    }

    private void addSnapshotSalesPayables(
            Map<Long, ItcAccountAmount> totals,
            List<TaxDocumentLine> taxLines,
            TaxAgency agency,
            BigDecimal sign) {
        for (TaxDocumentLine taxLine : taxLines) {
            if (!taxLine.isSalesTax() || !snapshotBelongsToAgency(taxLine, agency)) {
                continue;
            }
            ChartOfAccount account = configuredTaxAccount(
                    taxLine.getPayableAccountNumber(),
                    taxLine.getTaxItem() == null ? null : taxLine.getTaxItem().getPayableAccount(),
                    "Tax payable account not found");
            addConfiguredTaxAmount(totals, account, taxLine.getTaxAmount().multiply(sign),
                    AccountType.LIABILITY, "tax payable");
        }
    }

    private ChartOfAccount configuredTaxAccount(
            String accountNumber, ChartOfAccount fallback, String errorMessage) {
        if (accountNumber != null && !accountNumber.isBlank()) {
            return lookupAccount(accountNumber, errorMessage);
        }
        if (fallback != null) {
            return fallback;
        }
        throw new IllegalStateException(errorMessage);
    }

    private void addConfiguredTaxAmount(
            Map<Long, ItcAccountAmount> totals,
            ChartOfAccount account,
            BigDecimal amount,
            AccountType expectedType,
            String accountPurpose) {
        validateConfiguredTaxAccount(account, expectedType, accountPurpose);
        totals.merge(account.getId(), new ItcAccountAmount(account, amount),
                (existing, added) -> new ItcAccountAmount(
                        existing.account(), existing.amount().add(added.amount())));
    }

    private void validateConfiguredTaxAccount(
            ChartOfAccount account, AccountType expectedType, String accountPurpose) {
        if (account == null || !Boolean.TRUE.equals(account.getActive())
                || account.getAccountType() != expectedType
                || account.getCategory() == AccountCategory.BANK) {
            throw new IllegalStateException(
                    "Tax " + accountPurpose + " account must be active and have type " + expectedType);
        }
    }

    private void validateFilingJournalAccounts(List<JournalEntry> entries) {
        for (JournalEntry entry : entries) {
            ChartOfAccount account = entry.getAccount();
            if (!Boolean.TRUE.equals(account.getActive())
                    || account.getCategory() == AccountCategory.BANK) {
                throw new IllegalStateException(
                        "Tax filing journal cannot post to inactive or bank account "
                                + account.getAccountNumber());
            }
        }
    }

    private int addSignedJournalEntry(
            List<JournalEntry> entries, ChartOfAccount account, BigDecimal debitAmount,
            String description, int lineNumber) {
        if (debitAmount.compareTo(BigDecimal.ZERO) == 0) {
            return lineNumber;
        }
        JournalEntry entry = new JournalEntry();
        entry.setAccount(account);
        entry.setDebit(debitAmount.signum() > 0 ? debitAmount : BigDecimal.ZERO);
        entry.setCredit(debitAmount.signum() < 0 ? debitAmount.abs() : BigDecimal.ZERO);
        entry.setDescription(description);
        entry.setLineNumber(lineNumber);
        entries.add(entry);
        return lineNumber + 1;
    }

    private BigDecimal returnAmount(List<TaxReturnRowDTO> rows, String lineNumber) {
        return rows.stream()
                .filter(row -> lineNumber.equals(row.line()))
                .map(TaxReturnRowDTO::amount)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void addItcAmount(Map<Long, ItcAccountAmount> amounts, ChartOfAccount account, BigDecimal amount) {
        amounts.merge(account.getId(), new ItcAccountAmount(account, amount),
                (existing, added) -> new ItcAccountAmount(
                        existing.account(), existing.amount().add(added.amount())));
    }

    private GeneralJournal buildPaymentJournal(
            TaxFilingPeriod period, ChartOfAccount bank, LocalDate paymentDate, BigDecimal signedAmount) {
        if (!Set.of(CRA_CODE, RQ_CODE, MRQ2013_CODE).contains(period.getAgency().getCode())) {
            return buildConfiguredAgencyPaymentJournal(period, bank, paymentDate, signedAmount);
        }
        ChartOfAccount payable = lookupPayableAccount(period.getAgency());
        if (!Boolean.TRUE.equals(payable.getActive())
                || payable.getAccountType() != AccountType.LIABILITY) {
            throw new IllegalStateException(
                    "Tax payment requires an active tax payable liability account: "
                            + payable.getAccountNumber());
        }
        GeneralJournal jl = new GeneralJournal();
        jl.setJournalDate(paymentDate == null ? LocalDate.now() : paymentDate);
        jl.setNarrative("Payment to " + period.getAgency().getName()
            + " for filing " + period.getPeriodStart() + " to " + period.getPeriodEnd());
        jl.setReference("TAX-PAYMENT-" + period.getId());

        List<JournalEntry> entries = new ArrayList<>();

        int line = addSignedJournalEntry(entries, payable, signedAmount,
                "Settle " + period.getAgency().getCode() + " tax balance", 1);
        addSignedJournalEntry(entries, bank, signedAmount.negate(),
                (signedAmount.signum() < 0 ? "Tax refund received from " : "Cash payment to ")
                        + period.getAgency().getCode(), line);

        jl.setEntries(entries);
        return jl;
    }

    private GeneralJournal buildConfiguredAgencyPaymentJournal(
            TaxFilingPeriod period, ChartOfAccount bank, LocalDate paymentDate, BigDecimal signedAmount) {
        TaxAgency agency = period.getAgency();
        Map<Long, ItcAccountAmount> balances = new LinkedHashMap<>();
        for (Invoice invoice : invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                companyContext.requireCompanyId(), period.getPeriodStart(), period.getPeriodEnd())) {
            if (isIssuedInvoice(invoice)) {
                addSnapshotSalesPayables(balances, invoice.getTaxLines(), agency, BigDecimal.ONE);
            }
        }
        for (CreditNote note : issuedCreditNotes(period.getPeriodStart(), period.getPeriodEnd())) {
            addSnapshotSalesPayables(balances, note.getTaxLines(), agency, BigDecimal.ONE.negate());
        }
        for (JournalTaxContribution contribution : journalTaxContributions(
                agency, period.getPeriodStart(), period.getPeriodEnd(), false)) {
            TaxItem item = contribution.entry().getTaxItem();
            if (item.getPayableAccount() == null) {
                throw new IllegalStateException("Tax item " + item.getCode() + " has no payable account");
            }
            addConfiguredTaxAmount(balances, item.getPayableAccount(), contribution.amount(),
                    AccountType.LIABILITY, "tax payable");
        }

        ConfiguredAgencyItcBalances itcs = configuredAgencyItcBalances(
                agency, period.getPeriodStart(), period.getPeriodEnd());
        for (ItcAccountAmount amount : itcs.byPayableAccount().values()) {
            balances.merge(amount.account().getId(),
                    new ItcAccountAmount(amount.account(), amount.amount().negate()),
                    (existing, added) -> new ItcAccountAmount(
                            existing.account(), existing.amount().add(added.amount())));
        }
        BigDecimal mappedBalance = balances.values().stream()
                .map(ItcAccountAmount::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (mappedBalance.compareTo(period.getNetOwing()) != 0) {
            throw new IllegalStateException(
                    "Configured tax accounts do not reconcile to the amount payable for " + agency.getCode());
        }

        BigDecimal ratio = signedAmount.divide(period.getNetOwing(), 12, RoundingMode.HALF_UP);
        List<ItcAccountAmount> allocations = new ArrayList<>();
        BigDecimal allocated = BigDecimal.ZERO;
        List<ItcAccountAmount> nonZeroBalances = balances.values().stream()
                .filter(balance -> balance.amount().signum() != 0)
                .toList();
        for (int index = 0; index < nonZeroBalances.size(); index++) {
            ItcAccountAmount balance = nonZeroBalances.get(index);
            BigDecimal allocation = index == nonZeroBalances.size() - 1
                    ? signedAmount.subtract(allocated)
                    : balance.amount().multiply(ratio).setScale(2, RoundingMode.HALF_UP);
            allocations.add(new ItcAccountAmount(balance.account(), allocation));
            allocated = allocated.add(allocation);
        }
        if (allocations.isEmpty()) {
            throw new IllegalStateException("No configured tax accounts are available for this settlement");
        }

        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(paymentDate == null ? LocalDate.now() : paymentDate);
        journal.setNarrative("Payment to " + agency.getName()
                + " for filing " + period.getPeriodStart() + " to " + period.getPeriodEnd());
        journal.setReference("TAX-PAYMENT-" + period.getId());
        List<JournalEntry> entries = new ArrayList<>();
        int line = 1;
        for (ItcAccountAmount amount : allocations) {
            line = addSignedJournalEntry(entries, amount.account(), amount.amount(),
                    "Settle " + agency.getCode() + " tax payable", line);
        }
        addSignedJournalEntry(entries, bank, signedAmount.negate(),
                (signedAmount.signum() < 0 ? "Tax refund received from " : "Cash payment to ")
                        + agency.getCode(), line);
        journal.setEntries(entries);
        return journal;
    }

    private ChartOfAccount lookupPayableAccount(TaxAgency agency) {
        return switch (agency.getCode()) {
            case CRA_CODE -> lookupAccount("2310", "TPS Payable account (2310) not seeded");
            case RQ_CODE -> lookupAccount("2320", "TVQ Payable account (2320) not seeded");
            case MRQ2013_CODE -> lookupAccount("2340", "TPS/TVQ 2013 payable account (2340) not seeded");
            default -> throw new IllegalStateException(
                    "No default payable account mapping for tax agency " + agency.getCode());
        };
    }

    private ChartOfAccount lookupAccount(String number, String errorMsg) {
        return accountRepository.findByCompanyIdAndAccountNumber(companyContext.requireCompanyId(), number)
            .orElseThrow(() -> new IllegalStateException(errorMsg));
    }
}
