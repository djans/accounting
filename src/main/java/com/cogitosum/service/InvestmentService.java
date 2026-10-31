package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.InvestmentInstitutionRepository;
import com.cogitosum.repository.InvestmentSnapshotRepository;
import com.cogitosum.repository.InvestmentTransferRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class InvestmentService {

    private static final int MAX_CSV_BYTES = 10 * 1024 * 1024;
    private static final BigDecimal ZERO_MONEY = new BigDecimal("0.00");

    private final InvestmentInstitutionRepository institutionRepository;
    private final InvestmentSnapshotRepository snapshotRepository;
    private final InvestmentTransferRepository transferRepository;
    private final CurrentCompanyContext companyContext;

    public InvestmentService(InvestmentInstitutionRepository institutionRepository,
                            InvestmentSnapshotRepository snapshotRepository,
                            InvestmentTransferRepository transferRepository,
                            CurrentCompanyContext companyContext) {
        this.institutionRepository = institutionRepository;
        this.snapshotRepository = snapshotRepository;
        this.transferRepository = transferRepository;
        this.companyContext = companyContext;
    }

    @Transactional(readOnly = true)
    public List<InvestmentInstitution> findInstitutions() {
        return institutionRepository.findAllByCompany_IdOrderByNameAscAccountNumberAsc(
                companyContext.requireCompanyId());
    }

    @Transactional
    public InvestmentInstitution saveInstitution(InvestmentInstitution form) {
        Long companyId = companyContext.requireCompanyId();
        String name = requiredText(form.getName(), "Institution name", 160);
        String accountNumber = requiredText(form.getAccountNumber(), "Account number", 80);
        String currency = requiredText(form.getCurrency(), "Currency", 3).toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Currency must be a three-letter ISO code");
        }
        if (form.getType() == null) {
            throw new IllegalArgumentException("Institution type is required");
        }

        InvestmentInstitution institution;
        if (form.getId() == null) {
            if (institutionRepository.existsByCompany_IdAndAccountNumberIgnoreCase(companyId, accountNumber)) {
                throw new IllegalArgumentException("An investment account with this account number already exists");
            }
            institution = new InvestmentInstitution();
            institution.setCompany(companyContext.requireCompany());
        } else {
            institution = institutionRepository.findByIdAndCompany_Id(form.getId(), companyId)
                    .orElseThrow(() -> new IllegalArgumentException("Investment institution not found"));
            if (institutionRepository.existsByCompany_IdAndAccountNumberIgnoreCaseAndIdNot(
                    companyId, accountNumber, institution.getId())) {
                throw new IllegalArgumentException("An investment account with this account number already exists");
            }
            if (!institution.getCurrency().equalsIgnoreCase(currency)
                    && (snapshotRepository.hasHistoryForInstitution(companyId, institution.getId())
                    || transferRepository.hasHistoryForInstitution(companyId, institution.getId()))) {
                throw new IllegalArgumentException(
                        "Currency cannot be changed after investment history exists; create another account");
            }
        }
        institution.setName(name);
        institution.setAccountNumber(accountNumber);
        institution.setCurrency(currency);
        institution.setAddress(optionalText(form.getAddress(), 1000));
        institution.setType(form.getType());
        return institutionRepository.save(institution);
    }

    @Transactional(readOnly = true)
    public Optional<InvestmentInstitution> findInstitution(Long id) {
        return institutionRepository.findByIdAndCompany_Id(id, companyContext.requireCompanyId());
    }

    @Transactional(readOnly = true)
    public DashboardData getDashboard(Long requestedInstitutionId) {
        return getDashboard(requestedInstitutionId, null, null);
    }

    @Transactional(readOnly = true)
    public DashboardData getDashboard(Long requestedInstitutionId, String requestedTotalCurrency) {
        return getDashboard(requestedInstitutionId, requestedTotalCurrency, null);
    }

    @Transactional(readOnly = true)
    public DashboardData getDashboard(Long requestedInstitutionId, String requestedTotalCurrency,
                                      String requestedPeriodKey) {
        Long companyId = companyContext.requireCompanyId();
        List<InvestmentInstitution> institutions =
                institutionRepository.findAllByCompany_IdOrderByNameAscAccountNumberAsc(companyId);
        List<InvestmentSnapshot> snapshots = snapshotRepository.findAllForCompanyWithPositions(companyId);

        Map<Long, InvestmentSnapshot> latestByInstitution = new LinkedHashMap<>();
        for (InvestmentSnapshot snapshot : snapshots) {
            latestByInstitution.putIfAbsent(snapshot.getInstitution().getId(), snapshot);
        }
        List<AccountSummary> summaries = institutions.stream()
                .map(institution -> summary(institution, latestByInstitution.get(institution.getId())))
                .toList();
        Map<String, BigDecimal> marketValueTotals = new TreeMap<>();
        summaries.stream()
                .filter(account -> account.snapshotDate() != null)
                .forEach(account -> marketValueTotals.merge(
                        account.currency(), account.marketValue(), BigDecimal::add));

        boolean requestedIsValid = requestedInstitutionId != null
                && institutions.stream().anyMatch(item -> item.getId().equals(requestedInstitutionId));
        Long selectedId = requestedIsValid ? requestedInstitutionId : summaries.stream()
                    .filter(item -> item.snapshotDate() != null)
                    .map(AccountSummary::institutionId)
                    .findFirst()
                    .orElseGet(() -> institutions.isEmpty() ? null : institutions.getFirst().getId());
        List<ChartPoint> points;
        if (requestedTotalCurrency != null) {
            if (!marketValueTotals.containsKey(requestedTotalCurrency)) {
                throw new IllegalArgumentException("No investment history is available for currency "
                        + requestedTotalCurrency);
            }
            selectedId = summaries.stream()
                    .filter(account -> requestedTotalCurrency.equals(account.currency())
                            && account.snapshotDate() != null)
                    .map(AccountSummary::institutionId)
                    .findFirst()
                    .orElse(selectedId);
            points = totalMarketValueHistory(snapshots, requestedTotalCurrency);
        } else {
            Long chartInstitutionId = selectedId;
            points = chartInstitutionId == null ? List.of() : snapshots.stream()
                    .filter(snapshot -> snapshot.getInstitution().getId().equals(chartInstitutionId))
                    .sorted(Comparator.comparing(InvestmentSnapshot::getSnapshotDate)
                            .thenComparing(InvestmentSnapshot::getId))
                    .map(snapshot -> new ChartPoint(snapshot.getSnapshotDate(), marketValue(snapshot)))
                    .toList();
        }
        List<HistoryPeriod> availablePeriods = availableHistoryPeriods(points);
        HistoryPeriod selectedPeriod = requestedPeriodKey == null
                ? availablePeriods.stream().findFirst().orElse(null)
                : availablePeriods.stream()
                .filter(period -> period.key().equals(requestedPeriodKey))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "The selected performance period is not available for this history"));
        MarketValueChange marketValueChange = selectedPeriod == null
                ? null : calculateMarketValueChange(points, selectedPeriod);
        return new DashboardData(institutions, summaries, selectedId, requestedTotalCurrency, points,
                marketValueTotals, availablePeriods, selectedPeriod, marketValueChange);
    }

    private List<HistoryPeriod> availableHistoryPeriods(List<ChartPoint> points) {
        if (points.isEmpty()) {
            return List.of();
        }
        LocalDate latestDate = points.getLast().date();
        LocalDate firstDate = points.getFirst().date();
        return Arrays.stream(HistoryPeriod.values())
                .filter(period -> !firstDate.isAfter(period.startDate(latestDate)))
                .toList();
    }

    private MarketValueChange calculateMarketValueChange(List<ChartPoint> points, HistoryPeriod period) {
        ChartPoint latest = points.getLast();
        LocalDate requestedStart = period.startDate(latest.date());
        ChartPoint baseline = points.stream()
                .filter(point -> !point.date().isAfter(requestedStart))
                .reduce((first, next) -> next)
                .orElseThrow();
        BigDecimal amount = latest.marketValue().subtract(baseline.marketValue());
        BigDecimal percentage = baseline.marketValue().signum() == 0 ? null
                : amount.multiply(BigDecimal.valueOf(100))
                .divide(baseline.marketValue(), 2, RoundingMode.HALF_UP);
        return new MarketValueChange(baseline.date(), latest.date(), amount, percentage);
    }

    private List<ChartPoint> totalMarketValueHistory(List<InvestmentSnapshot> snapshots, String currency) {
        Map<LocalDate, List<InvestmentSnapshot>> snapshotsByDate = new TreeMap<>();
        snapshots.stream()
                .filter(snapshot -> currency.equals(snapshot.getInstitution().getCurrency()))
                .forEach(snapshot -> snapshotsByDate
                        .computeIfAbsent(snapshot.getSnapshotDate(), ignored -> new ArrayList<>())
                        .add(snapshot));

        Map<Long, InvestmentSnapshot> latestByInstitution = new HashMap<>();
        List<ChartPoint> points = new ArrayList<>();
        snapshotsByDate.forEach((date, dateSnapshots) -> {
            dateSnapshots.stream()
                    .sorted(Comparator.comparing(
                                    (InvestmentSnapshot snapshot) -> snapshot.getInstitution().getId())
                            .thenComparing(InvestmentSnapshot::getId))
                    .forEach(snapshot -> latestByInstitution.put(
                            snapshot.getInstitution().getId(), snapshot));
            BigDecimal total = latestByInstitution.values().stream()
                    .map(this::marketValue)
                    .reduce(ZERO_MONEY, BigDecimal::add);
            points.add(new ChartPoint(date, total));
        });
        return List.copyOf(points);
    }

    @Transactional(readOnly = true)
    public HistoryData getHistoryData() {
        Long companyId = companyContext.requireCompanyId();
        List<InvestmentInstitution> institutions =
                institutionRepository.findAllByCompany_IdOrderByNameAscAccountNumberAsc(companyId);
        List<InvestmentSnapshot> snapshots = snapshotRepository.findAllForCompanyWithPositions(companyId);
        List<InvestmentTransfer> transfers = transferRepository.findAllForCompany(companyId);
        List<HistoryEntry> history = new ArrayList<>();
        for (InvestmentSnapshot snapshot : snapshots) {
            history.add(new HistoryEntry(snapshot.getSnapshotDate(), HistoryType.SNAPSHOT,
                    snapshot.getInstitution().getName() + " · " + snapshot.getInstitution().getAccountNumber(),
                    snapshot.getInstitution().getCurrency(),
                    marketValue(snapshot), snapshot.getPositions().size(),
                    snapshot.getSourceFilename() == null ? snapshot.getSource().name() : snapshot.getSourceFilename(),
                    snapshot.getId(), snapshot.getPositions().stream()
                    .map(position -> new HistoryPosition(position.getSymbol(), position.getDescription(),
                            position.getQuantity(), position.getAverageUnitCost(), position.getAcquisitionValue(),
                            position.getMarketPrice(), position.getDayChangeAmount(), position.getDayChangePercent(),
                            position.getMarketValue(), position.getAccruedInterest(), position.getUnrealizedGain(),
                            position.getUnrealizedGainPercent(), position.getBorrowingValue()))
                    .toList()));
        }
        for (InvestmentTransfer transfer : transfers) {
            String detail = transfer.getFromInstitution().getName() + " → "
                    + transfer.getToInstitution().getName();
            if (transfer.getSymbol() != null && !transfer.getSymbol().isBlank()) {
                detail += " · " + transfer.getSymbol()
                        + (transfer.getQuantity() == null ? "" : " (" + transfer.getQuantity().stripTrailingZeros().toPlainString() + ")");
            }
            history.add(new HistoryEntry(transfer.getTransferDate(), HistoryType.TRANSFER, detail,
                    transfer.getFromInstitution().getCurrency(), transfer.getAmount(), 0, transfer.getNotes(),
                    null, List.of()));
        }
        history.sort(Comparator.comparing(HistoryEntry::date).reversed()
                .thenComparing(entry -> entry.type().ordinal()));
        Map<Long, InvestmentSnapshot> latestSnapshots = new LinkedHashMap<>();
        snapshots.stream()
                .sorted(Comparator.comparing(InvestmentSnapshot::getSnapshotDate).reversed()
                        .thenComparing(InvestmentSnapshot::getId, Comparator.reverseOrder()))
                .forEach(snapshot -> latestSnapshots.putIfAbsent(
                        snapshot.getInstitution().getId(), snapshot));
        List<CurrentPosition> currentPositions = latestSnapshots.values().stream()
                .flatMap(snapshot -> snapshot.getPositions().stream().map(position -> new CurrentPosition(
                        snapshot.getSnapshotDate(), snapshot.getInstitution().getName(),
                        snapshot.getInstitution().getAccountNumber(), snapshot.getInstitution().getCurrency(),
                        position.getSymbol(), position.getDescription(), position.getQuantity(),
                        position.getAcquisitionValue(), position.getMarketPrice(), position.getMarketValue(),
                        position.getUnrealizedGain())))
                .sorted(Comparator.comparing(CurrentPosition::institutionName)
                        .thenComparing(CurrentPosition::symbol))
                .toList();
        return new HistoryData(institutions, history, currentPositions);
    }

    @Transactional
    public void recordManualSnapshot(Long institutionId, LocalDate snapshotDate, List<PositionInput> inputs) {
        InvestmentInstitution institution = requireInstitution(institutionId);
        validateSnapshotDate(snapshotDate);
        if (institution.getType() == InvestmentInstitutionType.BANK) {
            throw new IllegalArgumentException("Bank snapshots must be recorded as a single balance");
        }
        if (inputs == null || inputs.isEmpty()) {
            throw new IllegalArgumentException("Add at least one investment position");
        }
        ensureSnapshotDateAvailable(institution, snapshotDate);
        InvestmentSnapshot snapshot = newSnapshot(institution, snapshotDate, InvestmentSnapshot.Source.MANUAL, null);
        Set<String> symbols = new HashSet<>();
        for (PositionInput input : inputs) {
            InvestmentPosition position = createPosition(input, symbols, false);
            snapshot.addPosition(position);
        }
        snapshotRepository.save(snapshot);
    }

    @Transactional
    public void recordBankBalance(Long institutionId, LocalDate snapshotDate, BigDecimal balance) {
        InvestmentInstitution institution = requireInstitution(institutionId);
        validateSnapshotDate(snapshotDate);
        if (institution.getType() != InvestmentInstitutionType.BANK) {
            throw new IllegalArgumentException("A bank balance can only be recorded for a bank account");
        }
        BigDecimal normalizedBalance = nonNegative(money(balance, "Bank balance"), "Bank balance");
        ensureSnapshotDateAvailable(institution, snapshotDate);
        InvestmentSnapshot snapshot = newSnapshot(institution, snapshotDate, InvestmentSnapshot.Source.MANUAL, null);
        InvestmentPosition position = createPosition(new PositionInput(
                "CASH", "Bank balance", BigDecimal.ONE, normalizedBalance, normalizedBalance,
                normalizedBalance, normalizedBalance, null, null, null, null, null, null),
                new HashSet<>(), false);
        snapshot.addPosition(position);
        snapshotRepository.save(snapshot);
    }

    @Transactional
    public int importCsv(MultipartFile file, LocalDate snapshotDate) {
        validateSnapshotDate(snapshotDate);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Choose a non-empty CSV file");
        }
        if (file.getSize() > MAX_CSV_BYTES) {
            throw new IllegalArgumentException("CSV file must not exceed 10 MiB");
        }

        List<ParsedPosition> positions;
        try {
            positions = parseCsv(file.getBytes());
        } catch (IOException exception) {
            throw new IllegalArgumentException("Could not read the uploaded CSV file", exception);
        }
        Long companyId = companyContext.requireCompanyId();
        Map<String, InvestmentInstitution> institutions = institutionRepository
                .findAllByCompany_IdOrderByNameAscAccountNumberAsc(companyId).stream()
                .collect(Collectors.toMap(item -> item.getAccountNumber().toUpperCase(Locale.ROOT),
                        Function.identity()));
        Map<InvestmentInstitution, List<ParsedPosition>> grouped = new LinkedHashMap<>();
        for (ParsedPosition parsed : positions) {
            InvestmentInstitution institution = institutions.get(parsed.accountNumber().toUpperCase(Locale.ROOT));
            if (institution == null) {
                throw new IllegalArgumentException("No investment account matches CSV account "
                        + parsed.accountNumber() + "; create it first");
            }
            if (!institution.getCurrency().equalsIgnoreCase(parsed.currency())) {
                throw new IllegalArgumentException("CSV currency " + parsed.currency()
                        + " does not match account " + parsed.accountNumber()
                        + " currency " + institution.getCurrency());
            }
            grouped.computeIfAbsent(institution, ignored -> new ArrayList<>()).add(parsed);
        }
        for (InvestmentInstitution institution : grouped.keySet()) {
            ensureSnapshotDateAvailable(institution, snapshotDate);
        }

        String filename = safeFilename(file.getOriginalFilename());
        for (Map.Entry<InvestmentInstitution, List<ParsedPosition>> entry : grouped.entrySet()) {
            InvestmentInstitution institution = entry.getKey();
            InvestmentSnapshot snapshot = newSnapshot(institution, snapshotDate,
                    InvestmentSnapshot.Source.CSV, filename);
            Set<String> symbols = new HashSet<>();
            for (ParsedPosition parsed : entry.getValue()) {
                snapshot.addPosition(createPosition(parsed.position(), symbols, true));
            }
            snapshotRepository.save(snapshot);
        }
        return positions.size();
    }

    @Transactional
    public void recordTransfer(Long fromInstitutionId, Long toInstitutionId, LocalDate transferDate,
                               BigDecimal amount, String symbol, BigDecimal quantity, String notes) {
        InvestmentInstitution from = requireInstitution(fromInstitutionId);
        InvestmentInstitution to = requireInstitution(toInstitutionId);
        if (from.getId().equals(to.getId())) {
            throw new IllegalArgumentException("Choose two different investment accounts");
        }
        if (!from.getCurrency().equals(to.getCurrency())) {
            throw new IllegalArgumentException("Investment transfers require accounts in the same currency");
        }
        if (transferDate == null || transferDate.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("Transfer date is required and cannot be in the future");
        }
        BigDecimal normalizedAmount = money(amount, "Transfer value");
        if (normalizedAmount.signum() <= 0) {
            throw new IllegalArgumentException("Transfer value must be greater than zero");
        }
        String normalizedSymbol = optionalText(symbol, 64);
        if ((normalizedSymbol == null) != (quantity == null)) {
            throw new IllegalArgumentException("For a securities transfer, enter both symbol and quantity");
        }
        BigDecimal normalizedQuantity = quantity;
        if (normalizedQuantity != null && normalizedQuantity.signum() <= 0) {
            throw new IllegalArgumentException("Transferred quantity must be greater than zero");
        }
        if (normalizedQuantity != null) {
            normalizedQuantity = decimal(normalizedQuantity, "Transferred quantity", 8);
        }

        InvestmentTransfer transfer = new InvestmentTransfer();
        transfer.setCompany(companyContext.requireCompany());
        transfer.setFromInstitution(from);
        transfer.setToInstitution(to);
        transfer.setTransferDate(transferDate);
        transfer.setAmount(normalizedAmount);
        transfer.setSymbol(normalizedSymbol);
        transfer.setQuantity(normalizedQuantity);
        transfer.setNotes(optionalText(notes, 1000));
        transferRepository.save(transfer);
    }

    private AccountSummary summary(InvestmentInstitution institution, InvestmentSnapshot snapshot) {
        if (snapshot == null) {
            return new AccountSummary(institution.getId(), institution.getName(), institution.getAccountNumber(),
                    institution.getCurrency(), null, 0, ZERO_MONEY, ZERO_MONEY, ZERO_MONEY, null);
        }
        BigDecimal acquisitionValue = snapshot.getPositions().stream()
                .map(InvestmentPosition::getAcquisitionValue).reduce(ZERO_MONEY, BigDecimal::add);
        BigDecimal marketValue = marketValue(snapshot);
        BigDecimal gain = marketValue.subtract(acquisitionValue);
        BigDecimal gainPercent = acquisitionValue.signum() == 0 ? null
                : gain.multiply(BigDecimal.valueOf(100)).divide(acquisitionValue, 2, RoundingMode.HALF_UP);
        return new AccountSummary(institution.getId(), institution.getName(), institution.getAccountNumber(),
                institution.getCurrency(), snapshot.getSnapshotDate(), snapshot.getPositions().size(),
                marketValue, acquisitionValue, gain, gainPercent);
    }

    private BigDecimal marketValue(InvestmentSnapshot snapshot) {
        return snapshot.getPositions().stream()
                .map(InvestmentPosition::getMarketValue)
                .reduce(ZERO_MONEY, BigDecimal::add);
    }

    private InvestmentSnapshot newSnapshot(InvestmentInstitution institution, LocalDate snapshotDate,
                                           InvestmentSnapshot.Source source, String filename) {
        InvestmentSnapshot snapshot = new InvestmentSnapshot();
        snapshot.setCompany(companyContext.requireCompany());
        snapshot.setInstitution(institution);
        snapshot.setSnapshotDate(snapshotDate);
        snapshot.setSource(source);
        snapshot.setSourceFilename(filename);
        return snapshot;
    }

    private InvestmentPosition createPosition(PositionInput input, Set<String> symbols, boolean imported) {
        String symbol = requiredText(input.symbol(), "Symbol", 64);
        if (!symbols.add(symbol.toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException("A snapshot cannot contain the same symbol more than once: " + symbol);
        }
        String description = requiredText(input.description(), "Description", 255);
        BigDecimal quantity = nonNegative(decimal(input.quantity(), "Quantity", 8), "Quantity");
        BigDecimal averageUnitCost = nonNegative(decimal(input.averageUnitCost(), "Average unit cost", 8),
                "Average unit cost");
        BigDecimal acquisitionValue = nonNegative(money(input.acquisitionValue(), "Acquisition value"),
                "Acquisition value");
        BigDecimal marketPrice = nonNegative(decimal(input.marketPrice(), "Market price", 8), "Market price");
        BigDecimal marketValue = nonNegative(money(input.marketValue(), "Market value"), "Market value");
        BigDecimal dayChangeAmount = input.dayChangeAmount() == null ? null
                : money(input.dayChangeAmount(), "Daily change");
        BigDecimal accruedInterest = input.accruedInterest() == null ? null
                : nonNegative(money(input.accruedInterest(), "Accrued interest"), "Accrued interest");
        BigDecimal unrealizedGain = imported && input.unrealizedGain() != null
                ? money(input.unrealizedGain(), "Unrealized gain") : marketValue.subtract(acquisitionValue);
        BigDecimal borrowingValue = input.borrowingValue() == null ? null
                : nonNegative(money(input.borrowingValue(), "Borrowing value"), "Borrowing value");
        InvestmentPosition position = new InvestmentPosition();
        position.setSymbol(symbol);
        position.setDescription(description);
        position.setQuantity(quantity);
        position.setAverageUnitCost(averageUnitCost);
        position.setAcquisitionValue(acquisitionValue);
        position.setMarketPrice(marketPrice);
        position.setDayChangeAmount(dayChangeAmount);
        position.setDayChangePercent(input.dayChangePercent());
        position.setMarketValue(marketValue);
        position.setAccruedInterest(accruedInterest);
        position.setUnrealizedGain(unrealizedGain);
        position.setUnrealizedGainPercent(input.unrealizedGainPercent());
        position.setBorrowingValue(borrowingValue);
        return position;
    }

    private InvestmentInstitution requireInstitution(Long institutionId) {
        if (institutionId == null) {
            throw new IllegalArgumentException("Select an investment account");
        }
        return institutionRepository.findByIdAndCompany_Id(institutionId, companyContext.requireCompanyId())
                .orElseThrow(() -> new IllegalArgumentException("Investment account not found"));
    }

    private void ensureSnapshotDateAvailable(InvestmentInstitution institution, LocalDate date) {
        if (snapshotRepository.existsForInstitutionOnDate(
                institution.getCompany().getId(), institution.getId(), date)) {
            throw new IllegalArgumentException("A valuation snapshot already exists for this account and date");
        }
    }

    private String safeFilename(String filename) {
        String normalized = optionalText(filename == null ? null : filename.replace('\\', '/'), 1024);
        if (normalized == null) {
            return null;
        }
        int separator = normalized.lastIndexOf('/');
        String baseName = separator < 0 ? normalized : normalized.substring(separator + 1);
        return baseName.length() <= 255 ? baseName : baseName.substring(0, 255);
    }

    private void validateSnapshotDate(LocalDate date) {
        if (date == null || date.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("Valuation date is required and cannot be in the future");
        }
    }

    private List<ParsedPosition> parseCsv(byte[] bytes) {
        String csv = decode(bytes);
        if (csv.startsWith("\uFEFF")) {
            csv = csv.substring(1);
        }
        List<List<String>> records = parseRecords(csv);
        if (records.size() < 2) {
            throw new IllegalArgumentException("CSV must contain a header and at least one position");
        }
        Map<String, Integer> headers = readHeaders(records.getFirst());
        List<ParsedPosition> result = new ArrayList<>();
        for (int index = 1; index < records.size(); index++) {
            List<String> row = records.get(index);
            if (row.stream().allMatch(value -> value == null || value.isBlank())) {
                continue;
            }
            int line = index + 1;
            if (row.size() != records.getFirst().size()) {
                throw new IllegalArgumentException("CSV row " + line + " has an unexpected number of columns");
            }
            String accountNumber = requiredText(value(row, headers, "account"), "Account number", 80);
            String currency = requiredText(value(row, headers, "currency"), "Currency", 3).toUpperCase(Locale.ROOT);
            if (!currency.matches("[A-Z]{3}")) {
                throw new IllegalArgumentException("CSV row " + line + " has an invalid currency");
            }
            PositionInput position = new PositionInput(
                    requiredText(value(row, headers, "symbol"), "Symbol", 64),
                    requiredText(value(row, headers, "description"), "Description", 255),
                    parseDecimal(value(row, headers, "quantity"), "Quantity", line, 8, true),
                    parseDecimal(value(row, headers, "averagecost"), "Average unit cost", line, 8, true),
                    parseDecimal(value(row, headers, "acquisitionvalue"), "Acquisition value", line, 2, true),
                    parseDecimal(value(row, headers, "marketprice"), "Market price", line, 8, true),
                    parseDecimal(value(row, headers, "marketvalue"), "Market value", line, 2, true),
                    parseDecimal(value(row, headers, "accruedinterest"), "Accrued interest", line, 2, false),
                    parseDecimal(value(row, headers, "daychangeamount"), "Daily change", line, 2, false),
                    parsePercent(value(row, headers, "daychangepercent"), "Daily change percent", line),
                    parseDecimal(value(row, headers, "unrealizedgain"), "Unrealized gain", line, 2, false),
                    parsePercent(value(row, headers, "unrealizedgainpercent"), "Unrealized gain percent", line),
                    parseDecimal(value(row, headers, "borrowingvalue"), "Borrowing value", line, 2, false));
            result.add(new ParsedPosition(accountNumber, currency, position));
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("CSV does not contain any investment positions");
        }
        return result;
    }

    private Map<String, Integer> readHeaders(List<String> record) {
        Map<String, Integer> headers = new HashMap<>();
        Set<String> supported = Set.of("account", "currency", "symbol", "description", "quantity", "averagecost",
                "acquisitionvalue", "marketprice", "daychangeamount", "daychangepercent", "marketvalue",
                "accruedinterest", "unrealizedgain", "unrealizedgainpercent", "borrowingvalue");
        for (int index = 0; index < record.size(); index++) {
            String normalized = normalizeHeader(record.get(index));
            String key = switch (normalized) {
                case "numerodecompte", "accountnumber", "account" -> "account";
                case "deviseducompte", "currency" -> "currency";
                case "symbole", "symbol" -> "symbol";
                case "description" -> "description";
                case "quantite", "quantity" -> "quantity";
                case "coutunitairemoyen", "averageunitcost" -> "averagecost";
                case "valeurdacquisition", "acquisitionvalue" -> "acquisitionvalue";
                case "prixdumarche", "marketprice" -> "marketprice";
                case "variationdujour$", "daychangeamount" -> "daychangeamount";
                case "variationdujour%", "daychangepercent" -> "daychangepercent";
                case "valeurmarchande", "marketvalue" -> "marketvalue";
                case "interetcouru", "accruedinterest" -> "accruedinterest";
                case "gainpertenonrealise", "unrealizedgain" -> "unrealizedgain";
                case "gainpertenonrealise%", "unrealizedgainpercent" -> "unrealizedgainpercent";
                case "valeurdemprunt", "borrowingvalue" -> "borrowingvalue";
                case "variationdujour" -> null;
                default -> throw new IllegalArgumentException("Unsupported CSV column: " + record.get(index));
            };
            if (key != null && headers.put(key, index) != null) {
                throw new IllegalArgumentException("Duplicate CSV column: " + record.get(index));
            }
        }
        if (!headers.keySet().containsAll(supported)) {
            Set<String> missing = new TreeSet<>(supported);
            missing.removeAll(headers.keySet());
            for (String optional : List.of("daychangeamount", "daychangepercent", "accruedinterest",
                    "unrealizedgain", "unrealizedgainpercent", "borrowingvalue")) {
                missing.remove(optional);
            }
            if (!missing.isEmpty()) {
                throw new IllegalArgumentException("CSV is missing required columns: " + String.join(", ", missing));
            }
        }
        return headers;
    }

    private String normalizeHeader(String header) {
        String normalized = Normalizer.normalize(header.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return normalized.replaceAll("[^a-z0-9%$]", "");
    }

    private String value(List<String> row, Map<String, Integer> headers, String key) {
        Integer index = headers.get(key);
        return index == null ? "" : row.get(index);
    }

    private BigDecimal parseDecimal(String text, String label, int row, int scale, boolean required) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            if (required) {
                throw new IllegalArgumentException("CSV row " + row + " " + label + " is required");
            }
            return null;
        }
        if (!value.matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)")) {
            throw new IllegalArgumentException("CSV row " + row + " has an invalid " + label);
        }
        try {
            return new BigDecimal(value).setScale(scale, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException exception) {
            throw new IllegalArgumentException("CSV row " + row + " has an invalid " + label, exception);
        }
    }

    private BigDecimal parsePercent(String text, String label, int row) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.endsWith("%")) {
            value = value.substring(0, value.length() - 1).trim();
        }
        return parseDecimal(value, label, row, 5, false);
    }

    private List<List<String>> parseRecords(String csv) {
        List<List<String>> records = new ArrayList<>();
        List<String> record = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean closedQuote = false;
        String normalized = csv.replace("\r\n", "\n").replace('\r', '\n');
        for (int index = 0; index < normalized.length(); index++) {
            char ch = normalized.charAt(index);
            if (quoted) {
                if (ch == '"') {
                    if (index + 1 < normalized.length() && normalized.charAt(index + 1) == '"') {
                        field.append('"');
                        index++;
                    } else {
                        quoted = false;
                        closedQuote = true;
                    }
                } else {
                    field.append(ch);
                }
            } else if (closedQuote) {
                if (ch == ';') {
                    record.add(field.toString());
                    field.setLength(0);
                    closedQuote = false;
                } else if (ch == '\n') {
                    record.add(field.toString());
                    records.add(record);
                    record = new ArrayList<>();
                    field.setLength(0);
                    closedQuote = false;
                } else if (!Character.isWhitespace(ch)) {
                    throw new IllegalArgumentException("Invalid CSV quoting");
                }
            } else if (ch == '"') {
                if (!field.isEmpty()) {
                    throw new IllegalArgumentException("Invalid CSV quoting");
                }
                quoted = true;
            } else if (ch == ';') {
                record.add(field.toString());
                field.setLength(0);
            } else if (ch == '\n') {
                record.add(field.toString());
                records.add(record);
                record = new ArrayList<>();
                field.setLength(0);
            } else {
                field.append(ch);
            }
        }
        if (quoted) {
            throw new IllegalArgumentException("Unterminated quoted CSV field");
        }
        if (!record.isEmpty() || !field.isEmpty() || closedQuote) {
            record.add(field.toString());
            records.add(record);
        }
        return records;
    }

    private String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException ignored) {
            return Charset.forName("windows-1252").decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    private String requiredText(String value, String label, int maxLength) {
        String normalized = optionalText(value, maxLength);
        if (normalized == null) {
            throw new IllegalArgumentException(label + " is required");
        }
        return normalized;
    }

    private String optionalText(String value, int maxLength) {
        String normalized = value == null ? null : value.trim();
        if (normalized == null || normalized.isEmpty()) {
            return null;
        }
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException("Text exceeds the maximum length of " + maxLength);
        }
        return normalized;
    }

    private BigDecimal decimal(BigDecimal value, String label, int scale) {
        if (value == null) {
            throw new IllegalArgumentException(label + " is required");
        }
        try {
            return value.setScale(scale, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(label + " has too many decimal places", exception);
        }
    }

    private BigDecimal money(BigDecimal value, String label) {
        return decimal(value, label, 2);
    }

    private BigDecimal nonNegative(BigDecimal value, String label) {
        if (value.signum() < 0) {
            throw new IllegalArgumentException(label + " must not be negative");
        }
        return value;
    }

    public record PositionInput(String symbol, String description, BigDecimal quantity, BigDecimal averageUnitCost,
                                BigDecimal acquisitionValue, BigDecimal marketPrice, BigDecimal marketValue,
                                BigDecimal accruedInterest, BigDecimal dayChangeAmount, BigDecimal dayChangePercent,
                                BigDecimal unrealizedGain, BigDecimal unrealizedGainPercent,
                                BigDecimal borrowingValue) {
    }

    public record AccountSummary(Long institutionId, String name, String accountNumber, String currency,
                                 LocalDate snapshotDate, int positionCount, BigDecimal marketValue,
                                 BigDecimal acquisitionValue, BigDecimal unrealizedGain,
                                 BigDecimal unrealizedGainPercent) {
    }

    public record ChartPoint(LocalDate date, BigDecimal marketValue) {
    }

    public record MarketValueChange(LocalDate fromDate, LocalDate toDate, BigDecimal amount,
                                    BigDecimal percentage) {
    }

    public enum HistoryPeriod {
        ONE_WEEK("1W", 1, ChronoUnit.WEEKS),
        ONE_MONTH("1M", 1, ChronoUnit.MONTHS),
        THREE_MONTHS("3M", 3, ChronoUnit.MONTHS),
        SIX_MONTHS("6M", 6, ChronoUnit.MONTHS),
        ONE_YEAR("1Y", 1, ChronoUnit.YEARS),
        THREE_YEARS("3Y", 3, ChronoUnit.YEARS),
        FIVE_YEARS("5Y", 5, ChronoUnit.YEARS),
        TEN_YEARS("10Y", 10, ChronoUnit.YEARS);

        private final String key;
        private final long amount;
        private final ChronoUnit unit;

        HistoryPeriod(String key, long amount, ChronoUnit unit) {
            this.key = key;
            this.amount = amount;
            this.unit = unit;
        }

        public String key() {
            return key;
        }

        private LocalDate startDate(LocalDate endDate) {
            return endDate.minus(amount, unit);
        }
    }

    public record DashboardData(List<InvestmentInstitution> institutions, List<AccountSummary> summaries,
                                Long selectedInstitutionId, String selectedTotalCurrency,
                                List<ChartPoint> chartPoints, Map<String, BigDecimal> marketValueTotals,
                                List<HistoryPeriod> availablePeriods, HistoryPeriod selectedPeriod,
                                MarketValueChange marketValueChange) {
    }

    public record HistoryData(List<InvestmentInstitution> institutions, List<HistoryEntry> entries,
                              List<CurrentPosition> currentPositions) {
    }

    public record CurrentPosition(LocalDate snapshotDate, String institutionName, String accountNumber,
                                  String currency, String symbol, String description, BigDecimal quantity,
                                  BigDecimal acquisitionValue, BigDecimal marketPrice, BigDecimal marketValue,
                                  BigDecimal unrealizedGain) {
    }

    public record HistoryEntry(LocalDate date, HistoryType type, String title, String currency,
                               BigDecimal amount, int positionCount, String detail, Long snapshotId,
                               List<HistoryPosition> positions) {
    }

    public record HistoryPosition(String symbol, String description, BigDecimal quantity,
                                  BigDecimal averageUnitCost, BigDecimal acquisitionValue, BigDecimal marketPrice,
                                  BigDecimal dayChangeAmount, BigDecimal dayChangePercent, BigDecimal marketValue,
                                  BigDecimal accruedInterest, BigDecimal unrealizedGain,
                                  BigDecimal unrealizedGainPercent, BigDecimal borrowingValue) {
    }

    public enum HistoryType {
        SNAPSHOT,
        TRANSFER
    }

    private record ParsedPosition(String accountNumber, String currency, PositionInput position) {
    }
}
