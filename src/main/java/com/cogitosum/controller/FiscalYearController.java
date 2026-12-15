package com.cogitosum.controller;

import com.cogitosum.entity.FiscalYear;
import com.cogitosum.dto.FiscalYearAuditEventDTO;
import com.cogitosum.dto.FiscalYearCreateRequest;
import com.cogitosum.dto.FiscalYearDTO;
import com.cogitosum.service.FiscalYearCloseService;
import com.cogitosum.service.FiscalYearService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/api/fiscal-years")
public class FiscalYearController {

    @Autowired
    private FiscalYearService fiscalYearService;

    @Autowired
    private FiscalYearCloseService fiscalYearCloseService;

    @PostMapping
    public ResponseEntity<FiscalYearDTO> createFiscalYear(@RequestBody FiscalYearCreateRequest request) {
        try {
            FiscalYear fiscalYear = fiscalYearService.createFiscalYear(
                    request.label(), request.startDate(), request.endDate());
            return new ResponseEntity<>(FiscalYearDTO.from(fiscalYear), HttpStatus.CREATED);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }
    }

    @GetMapping
    public ResponseEntity<List<FiscalYearDTO>> getAllFiscalYears() {
        try {
            return new ResponseEntity<>(fiscalYearService.getAll().stream()
                    .map(FiscalYearDTO::from)
                    .toList(), HttpStatus.OK);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<FiscalYearDTO> getFiscalYearById(@PathVariable Long id) {
        try {
            Optional<FiscalYear> fy = fiscalYearService.getById(id);
            return fy.map(f -> new ResponseEntity<>(FiscalYearDTO.from(f), HttpStatus.OK))
                    .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @GetMapping("/{id}/history")
    public ResponseEntity<List<FiscalYearAuditEventDTO>> getAuditHistory(@PathVariable Long id) {
        try {
            return new ResponseEntity<>(fiscalYearService.getAuditHistory(id).stream()
                    .map(FiscalYearAuditEventDTO::from)
                    .toList(), HttpStatus.OK);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @PutMapping("/{id}/close")
    public ResponseEntity<FiscalYearDTO> close(@PathVariable Long id) {
        try {
            return new ResponseEntity<>(FiscalYearDTO.from(fiscalYearCloseService.close(id)), HttpStatus.OK);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }
    }

    @PutMapping("/{id}/reopen")
    public ResponseEntity<FiscalYearDTO> reopen(@PathVariable Long id) {
        try {
            return new ResponseEntity<>(FiscalYearDTO.from(fiscalYearCloseService.reopen(id)), HttpStatus.OK);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteFiscalYear(@PathVariable Long id) {
        try {
            fiscalYearService.deleteFiscalYear(id);
            return new ResponseEntity<>(HttpStatus.NO_CONTENT);
        } catch (Exception e) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
}
