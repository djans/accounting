package com.cogitosum.controller;

import com.cogitosum.dto.GeneralJournalDTO;
import com.cogitosum.dto.JournalEntryDTO;
import com.cogitosum.dto.JournalReferenceDTO;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.Customer;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.entity.TaxAgency;
import com.cogitosum.entity.TaxItem;
import com.cogitosum.entity.Vendor;
import com.cogitosum.service.GeneralJournalService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.ArrayList;

@RestController
@RequestMapping("/api/journals")
public class GeneralJournalController {
    
    @Autowired
    private GeneralJournalService generalJournalService;
    
    @PostMapping
    public ResponseEntity<GeneralJournalDTO> createJournal(@RequestBody GeneralJournalDTO request) {
        try {
            GeneralJournal createdJournal = generalJournalService.createManualJournal(toEntity(request));
            return new ResponseEntity<>(toDto(createdJournal), HttpStatus.CREATED);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }
    }
    
    @GetMapping
    public ResponseEntity<List<GeneralJournalDTO>> getAllJournals() {
        try {
            List<GeneralJournalDTO> journals = generalJournalService.getAllJournals().stream()
                    .map(this::toDto)
                    .toList();
            return new ResponseEntity<>(journals, HttpStatus.OK);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    @GetMapping("/{id}")
    public ResponseEntity<GeneralJournalDTO> getJournalById(@PathVariable Long id) {
        try {
            Optional<GeneralJournal> journal = generalJournalService.getJournalById(id);
            return journal.map(j -> new ResponseEntity<>(toDto(j), HttpStatus.OK))
                    .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    @GetMapping("/number/{journalNumber}")
    public ResponseEntity<GeneralJournalDTO> getJournalByNumber(@PathVariable String journalNumber) {
        try {
            Optional<GeneralJournal> journal = generalJournalService.getJournalByNumber(journalNumber);
            return journal.map(j -> new ResponseEntity<>(toDto(j), HttpStatus.OK))
                    .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    @GetMapping("/status/{status}")
    public ResponseEntity<List<GeneralJournalDTO>> getJournalsByStatus(@PathVariable JournalStatus status) {
        try {
            List<GeneralJournalDTO> journals = generalJournalService.getJournalsByStatus(status).stream()
                    .map(this::toDto)
                    .toList();
            return new ResponseEntity<>(journals, HttpStatus.OK);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    @GetMapping("/date-range")
    public ResponseEntity<List<GeneralJournalDTO>> getJournalsByDateRange(
            @RequestParam LocalDate startDate,
            @RequestParam LocalDate endDate) {
        try {
            List<GeneralJournalDTO> journals = generalJournalService.getJournalsByDateRange(startDate, endDate)
                    .stream().map(this::toDto).toList();
            return new ResponseEntity<>(journals, HttpStatus.OK);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    @GetMapping("/posted/date-range")
    public ResponseEntity<List<GeneralJournalDTO>> getPostedJournalsByDateRange(
            @RequestParam LocalDate startDate,
            @RequestParam LocalDate endDate) {
        try {
            List<GeneralJournalDTO> journals = generalJournalService.getPostedJournalsByDateRange(startDate, endDate)
                    .stream().map(this::toDto).toList();
            return new ResponseEntity<>(journals, HttpStatus.OK);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    @PutMapping("/{id}")
    public ResponseEntity<GeneralJournalDTO> updateJournal(
            @PathVariable Long id, @RequestBody GeneralJournalDTO request) {
        try {
            GeneralJournal updatedJournal = generalJournalService.updateJournal(id, toEntity(request));
            if (updatedJournal != null) {
                return new ResponseEntity<>(toDto(updatedJournal), HttpStatus.OK);
            } else {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
            }
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }
    }
    
    @PutMapping("/{id}/post")
    public ResponseEntity<GeneralJournalDTO> postJournal(
            @PathVariable Long id,
            Authentication authentication) {
        try {
            GeneralJournal journal = generalJournalService.postJournal(id, authenticatedActor(authentication));
            if (journal != null) {
                return new ResponseEntity<>(toDto(journal), HttpStatus.OK);
            } else {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
            }
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }
    }
    
    @PutMapping("/{id}/reverse")
    public ResponseEntity<GeneralJournalDTO> reverseJournal(
            @PathVariable Long id,
            @RequestParam String reason,
            Authentication authentication) {
        try {
            GeneralJournal source = generalJournalService.getJournalById(id).orElse(null);
            if (source == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
            }
            if (!generalJournalService.isDirectlyEntered(source)) {
                throw new IllegalStateException("Source journals must be reversed through their source workflow");
            }
            GeneralJournal journal = generalJournalService.reverseJournal(
                    id, reason, java.time.LocalDate.now(), authenticatedActor(authentication));
            if (journal != null) {
                return new ResponseEntity<>(toDto(journal), HttpStatus.OK);
            } else {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
            }
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }
    }
    
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteJournal(@PathVariable Long id) {
        try {
            generalJournalService.deleteJournal(id);
            return new ResponseEntity<>(HttpStatus.NO_CONTENT);
        } catch (Exception e) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    private String authenticatedActor(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getName())) {
            throw new IllegalStateException("An authenticated user is required");
        }
        return authentication.getName();
    }

    private GeneralJournal toEntity(GeneralJournalDTO request) {
            GeneralJournal journal = new GeneralJournal();
            journal.setJournalDate(request.getJournalDate());
            journal.setNarrative(request.getNarrative());
            journal.setReference(request.getReference());
            if (request.getEntries() != null) {
                List<JournalEntry> entries = new ArrayList<>();
                int lineNumber = 1;
                for (JournalEntryDTO source : request.getEntries()) {
                    JournalEntry entry = new JournalEntry();
                    Long accountId = referenceId(source.getAccountId(), source.getAccount());
                    if (accountId != null) {
                        ChartOfAccount account = new ChartOfAccount();
                        account.setId(accountId);
                        entry.setAccount(account);
                    }
                    Long customerId = referenceId(source.getCustomerId(), source.getCustomer());
                    if (customerId != null) {
                        Customer customer = new Customer();
                        customer.setId(customerId);
                        entry.setCustomer(customer);
                    }
                    Long vendorId = referenceId(source.getVendorId(), source.getVendor());
                    if (vendorId != null) {
                        Vendor vendor = new Vendor();
                        vendor.setId(vendorId);
                        entry.setVendor(vendor);
                    }
                    Long taxAgencyId = referenceId(source.getTaxAgencyId(), source.getTaxAgency());
                    if (taxAgencyId != null) {
                        TaxAgency agency = new TaxAgency();
                        agency.setId(taxAgencyId);
                        entry.setTaxAgency(agency);
                    }
                    Long taxItemId = referenceId(source.getTaxItemId(), source.getTaxItem());
                    if (taxItemId != null) {
                        TaxItem taxItem = new TaxItem();
                        taxItem.setId(taxItemId);
                        entry.setTaxItem(taxItem);
                    }
                    entry.setDebit(source.getDebit());
                    entry.setCredit(source.getCredit());
                    entry.setDescription(source.getDescription());
                    entry.setLineNumber(source.getLineNumber() == null ? lineNumber : source.getLineNumber());
                    entries.add(entry);
                    lineNumber++;
                }
                journal.setEntries(entries);
            }
            return journal;
        }

    private GeneralJournalDTO toDto(GeneralJournal journal) {
            GeneralJournalDTO dto = new GeneralJournalDTO();
            dto.setId(journal.getId());
            dto.setJournalNumber(journal.getJournalNumber());
            dto.setJournalDate(journal.getJournalDate());
            dto.setNarrative(journal.getNarrative());
            dto.setReference(journal.getReference());
            dto.setStatus(journal.getStatus() == null ? null : journal.getStatus().name());
            dto.setPostedDate(journal.getPostedDate());
            dto.setPostedBy(journal.getPostedBy());
            dto.setEntries(journal.getEntries().stream().map(this::toDto).toList());
            return dto;
        }

    private JournalEntryDTO toDto(JournalEntry entry) {
            JournalEntryDTO dto = new JournalEntryDTO();
            if (entry.getAccount() != null) {
                dto.setAccountId(entry.getAccount().getId());
                dto.setAccountNumber(entry.getAccount().getAccountNumber());
                dto.setAccountName(entry.getAccount().getAccountName());
                JournalReferenceDTO account = reference(entry.getAccount().getId(),
                        entry.getAccount().getAccountNumber(), entry.getAccount().getAccountName(), null);
                dto.setAccount(account);
            }
            if (entry.getCustomer() != null) {
                dto.setCustomerId(entry.getCustomer().getId());
                dto.setCustomerName(entry.getCustomer().getBusinessName());
                dto.setCustomer(reference(entry.getCustomer().getId(), null,
                        entry.getCustomer().getBusinessName(), null));
            }
            if (entry.getVendor() != null) {
                dto.setVendorId(entry.getVendor().getId());
                dto.setVendorName(entry.getVendor().getBusinessName());
                dto.setVendor(reference(entry.getVendor().getId(), null,
                        entry.getVendor().getBusinessName(), null));
            }
            if (entry.getTaxAgency() != null) {
                dto.setTaxAgencyId(entry.getTaxAgency().getId());
                dto.setTaxAgencyName(entry.getTaxAgency().getName());
                dto.setTaxAgency(reference(entry.getTaxAgency().getId(), null,
                        entry.getTaxAgency().getName(), entry.getTaxAgency().getCode()));
            }
            if (entry.getTaxItem() != null) {
                dto.setTaxItemId(entry.getTaxItem().getId());
                dto.setTaxItemCode(entry.getTaxItem().getCode());
                dto.setTaxItem(reference(entry.getTaxItem().getId(), null,
                        entry.getTaxItem().getName(), entry.getTaxItem().getCode()));
            }
            dto.setDebit(entry.getDebit());
            dto.setCredit(entry.getCredit());
            dto.setDescription(entry.getDescription());
            dto.setLineNumber(entry.getLineNumber());
            return dto;
        }

    private Long referenceId(Long explicitId, JournalReferenceDTO reference) {
        return explicitId != null ? explicitId : reference == null ? null : reference.getId();
    }

    private JournalReferenceDTO reference(Long id, String number, String name, String code) {
        JournalReferenceDTO reference = new JournalReferenceDTO();
        reference.setId(id);
        reference.setNumber(number);
        reference.setName(name);
        reference.setCode(code);
        return reference;
    }
}
