package com.cogitosum.service;

import com.cogitosum.entity.Company;
import com.cogitosum.entity.InvestmentInstitution;
import com.cogitosum.entity.InvestmentInstitutionType;
import com.cogitosum.entity.InvestmentPosition;
import com.cogitosum.entity.InvestmentSnapshot;
import com.cogitosum.repository.InvestmentInstitutionRepository;
import com.cogitosum.repository.InvestmentSnapshotRepository;
import com.cogitosum.repository.InvestmentTransferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvestmentServiceTest {

    private final InvestmentInstitutionRepository institutionRepository =
            mock(InvestmentInstitutionRepository.class);
    private final InvestmentSnapshotRepository snapshotRepository = mock(InvestmentSnapshotRepository.class);
    private final InvestmentTransferRepository transferRepository = mock(InvestmentTransferRepository.class);
    private final CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
    private final Company company = new Company();
    private final InvestmentInstitution institution = new InvestmentInstitution();
    private InvestmentService service;

    @BeforeEach
    void setUp() {
        company.setId(1L);
        institution.setId(11L);
        institution.setCompany(company);
        institution.setName("Example Brokerage");
        institution.setAccountNumber("68AT4ZA");
        institution.setCurrency("CAD");
        institution.setType(InvestmentInstitutionType.BROKERAGE);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(companyContext.requireCompany()).thenReturn(company);
        when(institutionRepository.findAllByCompany_IdOrderByNameAscAccountNumberAsc(1L))
                .thenReturn(List.of(institution));
        when(institutionRepository.findByIdAndCompany_Id(11L, 1L)).thenReturn(java.util.Optional.of(institution));
        when(snapshotRepository.existsForInstitutionOnDate(1L, 11L, LocalDate.of(2026, 10, 18)))
                .thenReturn(false);
        doAnswer(invocation -> invocation.getArgument(0))
                .when(snapshotRepository).save(any(InvestmentSnapshot.class));
        service = new InvestmentService(institutionRepository, snapshotRepository, transferRepository, companyContext);
    }

    @Test
    void importsWindows1252PositionCsvAsADatedSnapshot() {
        String csv = """
                Numéro de compte;Devise du compte;Symbole;Description;Quantité;Coût unitaire moyen;Valeur d'acquisition;Prix du marché;Variation du jour $;Variation du jour %;Valeur marchande;Variation du jour;Intérêt couru;Gain/Perte Non réalisé;Gain/Perte Non réalisé %;Valeur d'emprunt
                "68AT4ZA";CAD;ABC;"Émetteur exemple";2;10.12500;20.25;11.00000;;;22.00;;;1.75;8.64%;
                """;
        MockMultipartFile file = new MockMultipartFile("file", "statement.csv", "text/csv",
                csv.getBytes(Charset.forName("windows-1252")));

        int imported = service.importCsv(file, LocalDate.of(2026, 10, 18));

        assertEquals(1, imported);
        var captor = org.mockito.ArgumentCaptor.forClass(InvestmentSnapshot.class);
        verify(snapshotRepository).save(captor.capture());
        InvestmentSnapshot snapshot = captor.getValue();
        assertEquals(InvestmentSnapshot.Source.CSV, snapshot.getSource());
        assertEquals("statement.csv", snapshot.getSourceFilename());
        assertEquals(LocalDate.of(2026, 10, 18), snapshot.getSnapshotDate());
        assertEquals("Émetteur exemple", snapshot.getPositions().getFirst().getDescription());
        assertEquals(new BigDecimal("22.00"), snapshot.getPositions().getFirst().getMarketValue());
        assertEquals(new BigDecimal("1.75"), snapshot.getPositions().getFirst().getUnrealizedGain());
        assertEquals(new BigDecimal("8.64000"), snapshot.getPositions().getFirst().getUnrealizedGainPercent());
    }

    @Test
    void rejectsCsvRowsThatDoNotMatchAConfiguredAccount() {
        when(institutionRepository.findAllByCompany_IdOrderByNameAscAccountNumberAsc(1L)).thenReturn(List.of());
        MockMultipartFile file = new MockMultipartFile("file", "statement.csv", "text/csv",
                minimalCsv("unknown-account").getBytes(Charset.forName("windows-1252")));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> service.importCsv(file, LocalDate.of(2026, 10, 18)));

        assertEquals("No investment account matches CSV account unknown-account; create it first",
                exception.getMessage());
    }

    @Test
    void exposesPositionsFromTheLatestSnapshotAsCurrentHoldings() {
        InvestmentSnapshot older = snapshot(21L, LocalDate.of(2026, 10, 17), "OLD");
        InvestmentSnapshot latest = snapshot(22L, LocalDate.of(2026, 10, 18), "NEW");
        latest.setSourceFilename("latest.csv");
        when(snapshotRepository.findAllForCompanyWithPositions(1L)).thenReturn(List.of(older, latest));

        InvestmentService.HistoryData history = service.getHistoryData();

        assertEquals(1, history.currentPositions().size());
        assertEquals("NEW", history.currentPositions().getFirst().symbol());
        assertEquals(LocalDate.of(2026, 10, 18), history.currentPositions().getFirst().snapshotDate());
        assertEquals("68AT4ZA", history.currentPositions().getFirst().accountNumber());
        assertEquals(2, history.entries().stream()
                .filter(entry -> entry.snapshotId() != null)
                .count());
        var latestHistoryEntry = history.entries().stream()
                .filter(entry -> Long.valueOf(22L).equals(entry.snapshotId()))
                .findFirst()
                .orElseThrow();
        assertEquals("latest.csv", latestHistoryEntry.detail());
        assertEquals(1, latestHistoryEntry.positions().size());
        assertEquals("NEW", latestHistoryEntry.positions().getFirst().symbol());
    }

    @Test
    void chartsCurrencyTotalsUsingEachAccountLatestKnownValuation() {
        InvestmentInstitution secondInstitution = new InvestmentInstitution();
        secondInstitution.setId(12L);
        secondInstitution.setCompany(company);
        secondInstitution.setName("Second Brokerage");
        secondInstitution.setAccountNumber("SECOND");
        secondInstitution.setCurrency("CAD");
        secondInstitution.setType(InvestmentInstitutionType.BROKERAGE);
        InvestmentInstitution usdInstitution = new InvestmentInstitution();
        usdInstitution.setId(13L);
        usdInstitution.setCompany(company);
        usdInstitution.setName("USD Brokerage");
        usdInstitution.setAccountNumber("USD-ACCOUNT");
        usdInstitution.setCurrency("USD");
        usdInstitution.setType(InvestmentInstitutionType.BROKERAGE);
        when(institutionRepository.findAllByCompany_IdOrderByNameAscAccountNumberAsc(1L))
                .thenReturn(List.of(institution, secondInstitution, usdInstitution));
        LocalDate firstDate = LocalDate.of(2026, 10, 1);
        LocalDate secondDate = LocalDate.of(2026, 10, 2);
        LocalDate thirdDate = LocalDate.of(2026, 10, 3);
        when(snapshotRepository.findAllForCompanyWithPositions(1L)).thenReturn(List.of(
                snapshot(33L, thirdDate, "FIRST", institution, "150.00"),
                snapshot(32L, secondDate, "SECOND", secondInstitution, "50.00"),
                snapshot(31L, firstDate, "FIRST", institution, "100.00"),
                snapshot(34L, thirdDate, "USD", usdInstitution, "300.00")));

        InvestmentService.DashboardData dashboard = service.getDashboard(null, "CAD");

        assertEquals(new BigDecimal("200.00"), dashboard.marketValueTotals().get("CAD"));
        assertEquals(new BigDecimal("300.00"), dashboard.marketValueTotals().get("USD"));
        assertEquals("CAD", dashboard.selectedTotalCurrency());
        assertEquals(List.of(
                        new InvestmentService.ChartPoint(firstDate, new BigDecimal("100.00")),
                        new InvestmentService.ChartPoint(secondDate, new BigDecimal("150.00")),
                        new InvestmentService.ChartPoint(thirdDate, new BigDecimal("200.00"))),
                dashboard.chartPoints());
    }

    @Test
    void listsOnlyAvailablePeriodsAndCalculatesMarketValueChange() {
        LocalDate monthStart = LocalDate.of(2026, 9, 18);
        LocalDate weekStart = LocalDate.of(2026, 10, 11);
        LocalDate latestDate = LocalDate.of(2026, 10, 18);
        when(snapshotRepository.findAllForCompanyWithPositions(1L)).thenReturn(List.of(
                snapshot(43L, latestDate, "ABC", institution, "140.00"),
                snapshot(42L, weekStart, "ABC", institution, "130.00"),
                snapshot(41L, monthStart, "ABC", institution, "120.00")));

        InvestmentService.DashboardData dashboard = service.getDashboard(11L, null, "1M");

        assertEquals(List.of(InvestmentService.HistoryPeriod.ONE_WEEK,
                        InvestmentService.HistoryPeriod.ONE_MONTH),
                dashboard.availablePeriods());
        assertEquals(InvestmentService.HistoryPeriod.ONE_MONTH, dashboard.selectedPeriod());
        assertEquals(new InvestmentService.MarketValueChange(
                        monthStart, latestDate, new BigDecimal("20.00"), new BigDecimal("16.67")),
                dashboard.marketValueChange());
    }

    @Test
    void recordsBankBalanceAsOneCashPosition() {
        institution.setType(InvestmentInstitutionType.BANK);

        service.recordBankBalance(11L, LocalDate.of(2026, 10, 18), new BigDecimal("39662.92"));

        var captor = org.mockito.ArgumentCaptor.forClass(InvestmentSnapshot.class);
        verify(snapshotRepository).save(captor.capture());
        InvestmentSnapshot snapshot = captor.getValue();
        InvestmentPosition balance = snapshot.getPositions().getFirst();
        assertEquals(InvestmentSnapshot.Source.MANUAL, snapshot.getSource());
        assertEquals(LocalDate.of(2026, 10, 18), snapshot.getSnapshotDate());
        assertEquals("CASH", balance.getSymbol());
        assertEquals(new BigDecimal("39662.92"), balance.getMarketValue());
        assertEquals(new BigDecimal("39662.92"), balance.getAcquisitionValue());
    }

    @Test
    void doesNotAllowSecurityRowsAsManualBankSnapshot() {
        institution.setType(InvestmentInstitutionType.BANK);

        assertThrows(IllegalArgumentException.class, () -> service.recordManualSnapshot(
                11L, LocalDate.of(2026, 10, 18), List.of(
                        new InvestmentService.PositionInput("ABC", "Security", BigDecimal.ONE,
                                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                                null, null, null, null, null, null))));
    }

    private InvestmentSnapshot snapshot(Long id, LocalDate date, String symbol) {
        return snapshot(id, date, symbol, institution, "11.00");
    }

    private InvestmentSnapshot snapshot(Long id, LocalDate date, String symbol,
                                        InvestmentInstitution account, String marketValue) {
        InvestmentSnapshot snapshot = new InvestmentSnapshot();
        snapshot.setId(id);
        snapshot.setCompany(company);
        snapshot.setInstitution(account);
        snapshot.setSnapshotDate(date);
        snapshot.setSource(InvestmentSnapshot.Source.CSV);
        InvestmentPosition position = new InvestmentPosition();
        position.setSymbol(symbol);
        position.setDescription("Test security");
        position.setQuantity(new BigDecimal("1.00000000"));
        position.setAcquisitionValue(new BigDecimal("10.00"));
        position.setMarketPrice(new BigDecimal("11.00"));
        position.setMarketValue(new BigDecimal(marketValue));
        position.setUnrealizedGain(new BigDecimal(marketValue).subtract(new BigDecimal("10.00")));
        snapshot.addPosition(position);
        return snapshot;
    }

    private String minimalCsv(String account) {
        return """
                Numéro de compte;Devise du compte;Symbole;Description;Quantité;Coût unitaire moyen;Valeur d'acquisition;Prix du marché;Valeur marchande
                %s;CAD;ABC;Example;2;10.00000;20.00;11.00000;22.00
                """.formatted(account);
    }
}
