package com.cogitosum.service;

import com.cogitosum.entity.Company;
import com.cogitosum.entity.TaxDocumentLine;
import com.cogitosum.entity.TaxGroup;
import com.cogitosum.entity.TaxItem;
import com.cogitosum.entity.TaxCode;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class TaxCalculationService {

    public TaxRegime toRegime(TaxCode taxCode, boolean sales) {
        BigDecimal gst = BigDecimal.ZERO;
        BigDecimal hst = BigDecimal.ZERO;
        BigDecimal qst = BigDecimal.ZERO;
        BigDecimal other = BigDecimal.ZERO;
        TaxGroup group = taxCode == null ? null
                : sales ? taxCode.getSalesTaxGroup() : taxCode.getPurchaseTaxGroup();
        if (group != null && group.getTaxItems() != null) {
            for (TaxItem item : group.getTaxItems()) {
                if (item == null || Boolean.FALSE.equals(item.getActive())
                        || sales && !Boolean.TRUE.equals(item.getForSales())
                        || !sales && !Boolean.TRUE.equals(item.getForPurchases())) {
                    continue;
                }
                switch (component(item.getCode())) {
                    case "GST" -> gst = gst.add(item.getRate());
                    case "HST" -> hst = hst.add(item.getRate());
                    case "QST" -> qst = qst.add(item.getRate());
                    default -> other = other.add(item.getRate());
                }
            }
        }
        return new TaxRegime(taxCode.getCode(), taxCode.getName(), gst, hst, qst, other);
    }

    public Breakdown calculate(TaxGroup group, BigDecimal taxableBase, boolean sales, Company company) {
        BigDecimal base = money(taxableBase);
        Map<String, TaxDocumentLine> linesByCode = new LinkedHashMap<>();
        if (group != null && group.getTaxItems() != null) {
            for (TaxItem item : group.getTaxItems()) {
                if (item == null || Boolean.FALSE.equals(item.getActive())
                        || sales && !Boolean.TRUE.equals(item.getForSales())
                        || !sales && !Boolean.TRUE.equals(item.getForPurchases())) {
                    continue;
                }
                if (item.getAgency() == null || blank(item.getCode()) || blank(item.getName())
                        || blank(item.getAgency().getCode()) || blank(item.getAgency().getName())
                        || item.getRate() == null || item.getRate().signum() < 0) {
                    throw new IllegalStateException("Tax item configuration is incomplete");
                }
                TaxDocumentLine line = new TaxDocumentLine();
                line.setCompany(company);
                line.setTaxItem(item);
                line.setTaxItemCode(item.getCode());
                line.setTaxItemName(item.getName());
                line.setTaxRate(item.getRate());
                line.setAgencyCode(item.getAgency().getCode());
                line.setAgencyName(item.getAgency().getName());
                line.setPayableAccountNumber(accountNumber(item.getPayableAccount()));
                line.setItcAccountNumber(accountNumber(item.getItcAccount()));
                line.setSalesReturnLine(normalize(item.getSalesReturnLine()));
                line.setPurchaseReturnLine(normalize(item.getPurchaseReturnLine()));
                line.setSalesTax(sales);
                line.setTaxableBase(base);
                line.setTaxAmount(base.multiply(item.getRate()).setScale(2, RoundingMode.HALF_UP));
                if (linesByCode.putIfAbsent(item.getCode(), line) != null) {
                    throw new IllegalStateException("Tax group contains duplicate tax item code: " + item.getCode());
                }
            }
        }

        BigDecimal gst = BigDecimal.ZERO;
        BigDecimal hst = BigDecimal.ZERO;
        BigDecimal qst = BigDecimal.ZERO;
        BigDecimal other = BigDecimal.ZERO;
        for (TaxDocumentLine line : linesByCode.values()) {
            switch (component(line.getTaxItemCode())) {
                case "GST" -> gst = gst.add(line.getTaxAmount());
                case "HST" -> hst = hst.add(line.getTaxAmount());
                case "QST" -> qst = qst.add(line.getTaxAmount());
                default -> other = other.add(line.getTaxAmount());
            }
        }
        List<TaxDocumentLine> lines = new ArrayList<>(linesByCode.values());
        return new Breakdown(lines, gst, hst, qst, other);
    }

    public static String component(String code) {
        String normalized = code == null ? "" : code.toUpperCase(Locale.ROOT);
        if (normalized.contains("HST") || normalized.contains("TVH")) return "HST";
        if (normalized.contains("GST") || normalized.contains("TPS")) return "GST";
        if (normalized.contains("QST") || normalized.contains("TVQ")) return "QST";
        return "OTHER";
    }

    private String accountNumber(com.cogitosum.entity.ChartOfAccount account) {
        return account == null ? null : account.getAccountNumber();
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private BigDecimal money(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO.setScale(2) : amount.setScale(2, RoundingMode.HALF_UP);
    }

    public record Breakdown(
            List<TaxDocumentLine> lines,
            BigDecimal gst,
            BigDecimal hst,
            BigDecimal qst,
            BigDecimal other) {
        public BigDecimal total() {
            return gst.add(hst).add(qst).add(other);
        }
    }
}
