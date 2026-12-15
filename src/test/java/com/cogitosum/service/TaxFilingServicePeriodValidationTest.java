package com.cogitosum.service;

import com.cogitosum.entity.Company;
import com.cogitosum.entity.TaxAgency;
import com.cogitosum.entity.TaxFilingPeriod;
import com.cogitosum.entity.TaxFilingStatus;
import com.cogitosum.repository.TaxAgencyRepository;
import com.cogitosum.repository.TaxFilingPeriodRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TaxFilingServicePeriodValidationTest {

    @Test
    void rejectsInvalidPeriodDates() {
        TaxFilingService service = service(mock(TaxFilingPeriodRepository.class),
                mock(TaxAgencyRepository.class), mock(CurrentCompanyContext.class));

        assertThrows(IllegalArgumentException.class,
                () -> service.createPeriod(1L, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 31)));
    }

    @Test
    void rejectsInactiveAgencyForNewPeriod() {
        TaxFilingPeriodRepository periods = mock(TaxFilingPeriodRepository.class);
        TaxAgencyRepository agencies = mock(TaxAgencyRepository.class);
        CurrentCompanyContext context = mock(CurrentCompanyContext.class);
        TaxAgency agency = new TaxAgency();
        agency.setActive(false);
        when(context.requireCompanyId()).thenReturn(1L);
        when(agencies.findByIdAndCompanyId(2L, 1L)).thenReturn(Optional.of(agency));
        TaxFilingService service = service(periods, agencies, context);

        assertThrows(IllegalArgumentException.class, () -> service.createPeriod(
                2L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)));

        verify(periods, never()).save(org.mockito.ArgumentMatchers.any(TaxFilingPeriod.class));
    }

    @Test
    void rejectsOverlappingActivePeriodForTheSameAgency() {
        TaxFilingPeriodRepository periods = mock(TaxFilingPeriodRepository.class);
        TaxAgencyRepository agencies = mock(TaxAgencyRepository.class);
        CurrentCompanyContext context = mock(CurrentCompanyContext.class);
        TaxAgency agency = new TaxAgency();
        TaxFilingPeriod existing = period(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31),
                TaxFilingStatus.FILED);
        when(context.requireCompanyId()).thenReturn(1L);
        when(agencies.findByIdAndCompanyId(2L, 1L)).thenReturn(Optional.of(agency));
        when(periods.findByCompanyIdAndAgencyId(1L, 2L)).thenReturn(List.of(existing));
        TaxFilingService service = service(periods, agencies, context);

        assertThrows(IllegalArgumentException.class, () -> service.createPeriod(
                2L, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31)));
    }

    @Test
    void permitsReusingACancelledPeriodRange() {
        TaxFilingPeriodRepository periods = mock(TaxFilingPeriodRepository.class);
        TaxAgencyRepository agencies = mock(TaxAgencyRepository.class);
        CurrentCompanyContext context = mock(CurrentCompanyContext.class);
        Company company = new Company();
        company.setId(1L);
        TaxAgency agency = new TaxAgency();
        when(context.requireCompanyId()).thenReturn(1L);
        when(context.requireCompany()).thenReturn(company);
        when(agencies.findByIdAndCompanyId(2L, 1L)).thenReturn(Optional.of(agency));
        when(periods.findByCompanyIdAndAgencyId(1L, 2L)).thenReturn(List.of(
                period(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31), TaxFilingStatus.CANCELLED)));
        when(periods.save(org.mockito.ArgumentMatchers.any(TaxFilingPeriod.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        TaxFilingService service = service(periods, agencies, context);

        TaxFilingPeriod created = service.createPeriod(
                2L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

        assertEquals(TaxFilingStatus.OPEN, created.getStatus());
    }

    @Test
    void filedPeriodsCannotBeCancelledWithoutReversingTheirJournal() {
        TaxFilingPeriodRepository periods = mock(TaxFilingPeriodRepository.class);
        CurrentCompanyContext context = mock(CurrentCompanyContext.class);
        when(context.requireCompanyId()).thenReturn(1L);
        when(periods.findLockedByIdAndCompanyId(3L, 1L)).thenReturn(Optional.of(
                period(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31), TaxFilingStatus.FILED)));
        TaxFilingService service = service(periods, mock(TaxAgencyRepository.class), context);

        assertThrows(IllegalStateException.class, () -> service.cancel(3L));

        verify(periods, never()).save(org.mockito.ArgumentMatchers.any(TaxFilingPeriod.class));
    }

    @Test
    void cancelledPeriodsCannotBeRecalculated() {
        TaxFilingPeriodRepository periods = mock(TaxFilingPeriodRepository.class);
        CurrentCompanyContext context = mock(CurrentCompanyContext.class);
        when(context.requireCompanyId()).thenReturn(1L);
        when(periods.findLockedByIdAndCompanyId(3L, 1L)).thenReturn(Optional.of(
                period(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31), TaxFilingStatus.CANCELLED)));
        TaxFilingService service = service(periods, mock(TaxAgencyRepository.class), context);

        assertThrows(IllegalStateException.class, () -> service.calculate(3L));

        verify(periods, never()).save(org.mockito.ArgumentMatchers.any(TaxFilingPeriod.class));
    }

    private TaxFilingService service(TaxFilingPeriodRepository periods, TaxAgencyRepository agencies,
                                     CurrentCompanyContext context) {
        TaxFilingService service = new TaxFilingService();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "periodRepository", periods);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "agencyRepository", agencies);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "companyContext", context);
        return service;
    }

    private TaxFilingPeriod period(LocalDate start, LocalDate end, TaxFilingStatus status) {
        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setPeriodStart(start);
        period.setPeriodEnd(end);
        period.setStatus(status);
        return period;
    }
}
