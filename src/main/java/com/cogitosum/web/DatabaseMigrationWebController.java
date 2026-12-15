package com.cogitosum.web;

import com.cogitosum.config.LoggingCategory;
import com.cogitosum.migration.v1.InitialDataMigrationService;
import com.cogitosum.migration.v1.MigrationImportSummary;
import com.cogitosum.migration.v1.MigrationPreview;
import com.cogitosum.migration.v1.MigrationValidationError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.context.i18n.LocaleContextHolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Controller
@RequestMapping("/database/migration")
public class DatabaseMigrationWebController {

    private static final Logger log = LoggerFactory.getLogger(DatabaseMigrationWebController.class);
    private static final List<String> EXAMPLE_PACKAGE_FILES_V1 = List.of(
        "manifest.json",
        "accounts.csv",
        "customers.csv",
        "vendors.csv",
        "invoices.csv",
        "invoice_lines.csv",
        "bills.csv",
        "bill_lines.csv",
        "journal_entries.csv",
        "journal_lines.csv"
    );
    private static final List<String> EXAMPLE_PACKAGE_FILES_V2 = List.of(
        "manifest.json",
        "accounts.csv",
        "customers.csv",
        "vendors.csv",
        "invoices.csv",
        "invoice_lines.csv",
        "bills.csv",
        "bill_lines.csv",
        "journal_entries.csv",
        "journal_lines.csv",
        "tax_agencies.csv",
        "tax_items.csv",
        "tax_groups.csv",
        "tax_group_items.csv",
        "tax_codes.csv",
        "payments.csv",
        "bill_payments.csv"
    );
    private static final List<String> EXAMPLE_PACKAGE_FILES_V3 = List.of(
        "manifest.json",
        "accounts.csv",
        "customers.csv",
        "vendors.csv",
        "invoices.csv",
        "invoice_lines.csv",
        "bills.csv",
        "bill_lines.csv",
        "journal_entries.csv",
        "journal_lines.csv",
        "tax_agencies.csv",
        "tax_items.csv",
        "tax_groups.csv",
        "tax_group_items.csv",
        "tax_codes.csv",
        "payments.csv",
        "bill_payments.csv",
        "credit_notes.csv",
        "credit_note_lines.csv"
    );
    private static final List<String> EXAMPLE_PACKAGE_FILES_V4 = List.of(
        "manifest.json",
        "accounts.csv",
        "customers.csv",
        "vendors.csv",
        "invoices.csv",
        "invoice_lines.csv",
        "bills.csv",
        "bill_lines.csv",
        "journal_entries.csv",
        "journal_lines.csv",
        "tax_agencies.csv",
        "tax_items.csv",
        "tax_groups.csv",
        "tax_group_items.csv",
        "tax_codes.csv",
        "payments.csv",
        "bill_payments.csv",
        "credit_notes.csv",
        "credit_note_lines.csv",
        "tax_document_lines.csv"
    );

    private final InitialDataMigrationService migrationService;
    private final MessageSource messageSource;

    public DatabaseMigrationWebController(InitialDataMigrationService migrationService, MessageSource messageSource) {
        this.migrationService = migrationService;
        this.messageSource = messageSource;
    }

    @GetMapping
    public String page(Model model, Authentication authentication) {
        requireSuperAdmin(authentication);
        populatePage(model);
        return "database/migration";
    }

    @GetMapping("/documentation")
    public String documentation(Model model, Authentication authentication) {
        requireSuperAdmin(authentication);
        populatePage(model);
        return "database/migration-documentation";
    }

    @GetMapping(value = "/example-package", produces = "application/zip")
    public ResponseEntity<byte[]> downloadExamplePackage(Authentication authentication) throws IOException {
        requireSuperAdmin(authentication);
        return createExamplePackage("v1", EXAMPLE_PACKAGE_FILES_V1, "initial-data-migration-v1-example.zip");
    }

    @GetMapping(value = "/example-package/v2", produces = "application/zip")
    public ResponseEntity<byte[]> downloadCurrentExamplePackage(Authentication authentication) throws IOException {
        requireSuperAdmin(authentication);
        return createExamplePackage("v2", EXAMPLE_PACKAGE_FILES_V2, "initial-data-migration-v2-example.zip");
    }

    @GetMapping(value = "/example-package/v4", produces = "application/zip")
    public ResponseEntity<byte[]> downloadVersionFourExamplePackage(Authentication authentication) throws IOException {
        requireSuperAdmin(authentication);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            for (String filename : EXAMPLE_PACKAGE_FILES_V4) {
                String version = filename.equals("manifest.json") || filename.equals("tax_document_lines.csv")
                        ? "v4" : filename.startsWith("credit_note") ? "v3" : "v2";
                ClassPathResource resource = new ClassPathResource("migration/examples/" + version + "/" + filename);
                byte[] content;
                try (InputStream input = resource.getInputStream()) {
                    content = input.readAllBytes();
                }
                if (filename.equals("invoices.csv")) {
                    content = appendCsvRow(content,
                            "invoice-002,EX-INV-002,customer-001,2026-07-02,2026-08-01,CREDITED,"
                                    + "50.00,2.50,0.00,0.00,52.50,52.50,QC,Invoice fully paid before full credit");
                } else if (filename.equals("invoice_lines.csv")) {
                    content = appendCsvRow(content,
                            "invoice-line-002,invoice-002,1,Original service,1.00,50.00,50.00");
                }
                if (filename.equals("invoices.csv") || filename.equals("bills.csv")
                        || filename.equals("credit_notes.csv")) {
                    content = appendCsvColumn(content, "other_tax_amount", "0.00");
                }
                zip.putNextEntry(new ZipEntry(filename));
                zip.write(content);
                zip.closeEntry();
            }
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"initial-data-migration-v4-example.zip\"")
                .body(output.toByteArray());
    }

    @GetMapping(value = "/example-package/v3", produces = "application/zip")
    public ResponseEntity<byte[]> downloadVersionThreeExamplePackage(Authentication authentication) throws IOException {
        requireSuperAdmin(authentication);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            for (String filename : EXAMPLE_PACKAGE_FILES_V3) {
                String version = filename.equals("manifest.json")
                        || filename.startsWith("credit_note") ? "v3" : "v2";
                ClassPathResource resource = new ClassPathResource("migration/examples/" + version + "/" + filename);
                byte[] content;
                try (InputStream input = resource.getInputStream()) {
                    content = input.readAllBytes();
                }
                if (filename.equals("invoices.csv")) {
                    content = appendCsvRow(content,
                        "invoice-002,EX-INV-002,customer-001,2026-07-02,2026-08-01,CREDITED,"
                            + "50.00,2.50,0.00,0.00,52.50,52.50,QC,Invoice fully paid before full credit");
                } else if (filename.equals("invoice_lines.csv")) {
                    content = appendCsvRow(content,
                        "invoice-line-002,invoice-002,1,Original service,1.00,50.00,50.00");
                }
                zip.putNextEntry(new ZipEntry(filename));
                zip.write(content);
                zip.closeEntry();
            }
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/zip"))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"initial-data-migration-v3-example.zip\"")
            .body(output.toByteArray());
    }

    private byte[] appendCsvRow(byte[] original, String row) {
        String content = new String(original, StandardCharsets.UTF_8);
        if (!content.endsWith("\n") && !content.endsWith("\r")) {
            content += "\n";
        }
        return (content + row + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private byte[] appendCsvColumn(byte[] original, String column, String value) {
        String content = new String(original, StandardCharsets.UTF_8);
        String[] rows = content.stripTrailing().split("\\R");
        StringBuilder result = new StringBuilder(rows[0]).append(',').append(column).append('\n');
        for (int index = 1; index < rows.length; index++) {
            result.append(rows[index]).append(',').append(value).append('\n');
        }
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }

    private ResponseEntity<byte[]> createExamplePackage(String version, List<String> filenames,
                                                        String downloadFilename) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            for (String filename : filenames) {
                zip.putNextEntry(new ZipEntry(filename));
                ClassPathResource resource = new ClassPathResource("migration/examples/" + version + "/" + filename);
                try (InputStream input = resource.getInputStream()) {
                    input.transferTo(zip);
                }
                zip.closeEntry();
            }
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/zip"))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + downloadFilename + "\"")
            .body(output.toByteArray());
    }

    @PostMapping("/validate")
    public String validate(@RequestParam("file") MultipartFile file, Model model, Authentication authentication) {
        requireSuperAdmin(authentication);
        populatePage(model);
        try {
            MigrationPreview preview = migrationService.preview(file.getBytes(), authentication.getName());
            model.addAttribute("preview", preview);
        } catch (Exception ex) {
            try (LoggingCategory.Scope ignored = LoggingCategory.open(LoggingCategory.ERROR)) {
                log.warn("Migration package validation failed before parsing", ex);
            }
            model.addAttribute("preview", new MigrationPreview(null, java.util.Map.of(),
                List.of(new MigrationValidationError("manifest.json", 0,
                    message("database.migration.error.unreadable")))));
        }
        return "database/migration";
    }

    @PostMapping("/import")
    public String importValidated(@RequestParam("confirmationToken") String confirmationToken,
                                  @RequestParam(value = "confirmation", required = false) String confirmation,
                                  Authentication authentication, RedirectAttributes attributes) {
        requireSuperAdmin(authentication);
        if (!"IMPORT".equals(confirmation)) {
            attributes.addFlashAttribute("flashError", message("database.migration.error.confirmation"));
            return "redirect:/database/migration";
        }
        try {
            MigrationImportSummary result = migrationService.confirmAndImport(confirmationToken, authentication.getName());
            attributes.addFlashAttribute("flashSuccess",
                message("database.migration.success", result.totalRows()));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            attributes.addFlashAttribute("flashError", ex.getMessage());
        } catch (Exception ex) {
            try (LoggingCategory.Scope ignored = LoggingCategory.open(LoggingCategory.ERROR)) {
                log.error("Confirmed migration import failed", ex);
            }
            attributes.addFlashAttribute("flashError", message("database.migration.error.failed"));
        }
        return "redirect:/database/migration";
    }

    private void populatePage(Model model) {
        model.addAttribute("active", "admin-reset");
    }

    private String message(String code, Object... arguments) {
        return messageSource.getMessage(code, arguments, LocaleContextHolder.getLocale());
    }

    private void requireSuperAdmin(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || !authentication.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Super administrator role required");
        }
    }
}
