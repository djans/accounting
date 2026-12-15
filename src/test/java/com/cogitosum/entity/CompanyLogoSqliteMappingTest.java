package com.cogitosum.entity;

import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class CompanyLogoSqliteMappingTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void loadsCompanyLogoThroughEagerUserAssociation() throws Exception {
        Path databaseFile = temporaryDirectory.resolve("company-logo.sqlite");
        String jdbcUrl = "jdbc:sqlite:" + databaseFile.toString().replace('\\', '/');
        byte[] logo = {0x12, 0x34, 0x56, 0x78};
        initializeDatabase(jdbcUrl, logo);

        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.driver_class", "org.sqlite.JDBC")
                .applySetting("hibernate.connection.url", jdbcUrl)
                .applySetting("hibernate.dialect", "org.hibernate.community.dialect.SQLiteDialect")
                .applySetting("hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .build();

        try (SessionFactory sessionFactory = new MetadataSources(registry)
                .addAnnotatedClass(Company.class)
                .addAnnotatedClass(UserAccount.class)
                .buildMetadata()
                .buildSessionFactory();
             var session = sessionFactory.openSession()) {
            UserAccount user = session.createQuery(
                            "from UserAccount where email = :email", UserAccount.class)
                    .setParameter("email", "sqlite-logo@example.test")
                    .getSingleResult();

            assertNotNull(user.getCompany());
            assertArrayEquals(logo, user.getCompany().getLogoData());
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @Test
    void loadsInvoiceTemplateBinaryContentWithSqliteDialect() throws Exception {
        Path databaseFile = temporaryDirectory.resolve("invoice-template.sqlite");
        String jdbcUrl = "jdbc:sqlite:" + databaseFile.toString().replace('\\', '/');
        initializeDatabase(jdbcUrl, new byte[] {0x12});
        byte[] templateData = {0x12, 0x34, 0x56, 0x78};
        try (Connection connection = DriverManager.getConnection(jdbcUrl);
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO invoice_templates (
                         id, company_id, name, language_tag, original_filename, template_data, created_at
                     ) VALUES ('sqlite-template', 1, 'Test', 'en', 'test.docx', ?,
                         '2026-01-01 00:00:00')
                     """)) {
            statement.setBytes(1, templateData);
            statement.executeUpdate();
        }

        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.driver_class", "org.sqlite.JDBC")
                .applySetting("hibernate.connection.url", jdbcUrl)
                .applySetting("hibernate.dialect", "org.hibernate.community.dialect.SQLiteDialect")
                .applySetting("hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .build();

        try (SessionFactory sessionFactory = new MetadataSources(registry)
                .addAnnotatedClass(Company.class)
                .addAnnotatedClass(InvoiceTemplate.class)
                .buildMetadata()
                .buildSessionFactory();
             var session = sessionFactory.openSession()) {
            InvoiceTemplate template = session.find(InvoiceTemplate.class, "sqlite-template");

            assertNotNull(template);
            assertArrayEquals(templateData, template.getTemplateData());
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @Test
    void loadsFinalInvoicePdfBinaryContentWithSqliteDialect() throws Exception {
        Path databaseFile = temporaryDirectory.resolve("invoice-final-pdf.sqlite");
        String jdbcUrl = "jdbc:sqlite:" + databaseFile.toString().replace('\\', '/');
        initializeDatabase(jdbcUrl, new byte[] {0x12});
        byte[] pdfData = {0x25, 0x50, 0x44, 0x46};
        try (Connection connection = DriverManager.getConnection(jdbcUrl);
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO invoice_final_pdfs (invoice_id, pdf_data, created_at)
                     VALUES (1, ?, '2026-01-01 00:00:00')
                     """)) {
            statement.setBytes(1, pdfData);
            statement.executeUpdate();
        }

        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.driver_class", "org.sqlite.JDBC")
                .applySetting("hibernate.connection.url", jdbcUrl)
                .applySetting("hibernate.dialect", "org.hibernate.community.dialect.SQLiteDialect")
                .applySetting("hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .build();

        try (SessionFactory sessionFactory = new MetadataSources(registry)
                .addAnnotatedClass(InvoiceFinalPdf.class)
                .buildMetadata()
                .buildSessionFactory();
             var session = sessionFactory.openSession()) {
            InvoiceFinalPdf storedPdf = session.find(InvoiceFinalPdf.class, 1L);

            assertNotNull(storedPdf);
            assertArrayEquals(pdfData, storedPdf.getPdfData());
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private void initializeDatabase(String jdbcUrl, byte[] logo) throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.sqlite.JDBC");
        dataSource.setUrl(jdbcUrl);
        new ResourceDatabasePopulator(new ClassPathResource("schema-sqlite.sql"))
                .execute(dataSource);

        try (Connection connection = DriverManager.getConnection(jdbcUrl)) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO companies (
                        id, name, legal_name, email, phone, address, city, province, postal_code,
                        country, currency, default_tax_province, fiscal_year_start_month,
                        posted_journal_editing_enabled, logo_data, created_at, updated_at
                    ) VALUES (1, 'Test Company', 'Test Company Ltd.', 'company@example.test',
                        '555-0100', '1 Main Street', 'Toronto', 'ON', 'M5H 2N2', 'Canada',
                        'CAD', 'ON', 1, 0, ?, '2026-01-01 00:00:00', '2026-01-01 00:00:00')
                    """)) {
                statement.setBytes(1, logo);
                statement.executeUpdate();
            }

            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO app_users (
                        id, company_id, full_name, email, password_hash, role, enabled,
                        created_at, updated_at
                    ) VALUES (1, 1, 'SQLite Test User', 'sqlite-logo@example.test',
                        'not-used', 'ADMIN', 1, '2026-01-01 00:00:00', '2026-01-01 00:00:00')
                    """)) {
                statement.executeUpdate();
            }
        }
    }
}
