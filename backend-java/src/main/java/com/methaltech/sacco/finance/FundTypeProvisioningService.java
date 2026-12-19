package com.methaltech.sacco.finance;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Seeds the three built-in fund sources (Savings, Shares, Welfare) for a newly created SACCO, so the
 * fund-source registry is populated from day one. A default product is also created under each source,
 * together with one General Loan product. Additional products remain optional SACCO configuration.
 * Public so tenant onboarding (a different package) can trigger provisioning while the entity and
 * repository stay package-private. Idempotent: existing funds for the tenant are left untouched.
 */
@Service
public class FundTypeProvisioningService {

    private final FundTypeRepository fundTypeRepository;
    private final FinancialProductRepository financialProductRepository;

    FundTypeProvisioningService(
            FundTypeRepository fundTypeRepository,
            FinancialProductRepository financialProductRepository) {
        this.fundTypeRepository = fundTypeRepository;
        this.financialProductRepository = financialProductRepository;
    }

    public void seedDefaults(String tenantId, String createdByUserId) {
        seed(tenantId, "savings", "Savings", 1, createdByUserId);
        seed(tenantId, "shares", "Shares", 2, createdByUserId);
        seed(tenantId, "welfare", "Welfare", 3, createdByUserId);
        seedProduct(tenantId, "savings", "SAVINGS", "savings", "Ordinary Savings", createdByUserId);
        seedProduct(tenantId, "shares", "SHARES", "shares", "Ordinary Shares", createdByUserId);
        seedProduct(tenantId, "welfare", "WELFARE", "welfare", "General Welfare", createdByUserId);
        seedProduct(tenantId, "loan", "GENERAL_LOAN", "general_loan", "General Loan", createdByUserId);
    }

    private void seed(String tenantId, String code, String name, int displayOrder, String createdByUserId) {
        if (fundTypeRepository.existsByTenantIdAndCodeIgnoreCase(tenantId, code)) return;
        fundTypeRepository.save(new FundType(
                "fundtype_" + tenantId + "_" + code,
                tenantId,
                code,
                name,
                code,           // built-in funds use their own code as their basis
                null,
                true,           // isSystem
                true,           // active
                displayOrder,
                createdByUserId));
    }

    private void seedProduct(
            String tenantId,
            String source,
            String code,
            String ledgerCode,
            String name,
            String createdByUserId) {
        if (financialProductRepository.existsByTenantIdAndLedgerCodeIgnoreCase(tenantId, ledgerCode)) return;
        financialProductRepository.save(new FinancialProduct(
                "product_" + UUID.randomUUID(),
                tenantId,
                source,
                code,
                ledgerCode,
                name,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                createdByUserId));
    }
}
