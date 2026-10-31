package com.cogitosum.repository;

import com.cogitosum.entity.InvestmentInstitution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InvestmentInstitutionRepository extends JpaRepository<InvestmentInstitution, Long> {

    List<InvestmentInstitution> findAllByCompany_IdOrderByNameAscAccountNumberAsc(Long companyId);

    Optional<InvestmentInstitution> findByIdAndCompany_Id(Long id, Long companyId);

    boolean existsByCompany_IdAndAccountNumberIgnoreCaseAndIdNot(
            Long companyId, String accountNumber, Long id);

    boolean existsByCompany_IdAndAccountNumberIgnoreCase(Long companyId, String accountNumber);
}
