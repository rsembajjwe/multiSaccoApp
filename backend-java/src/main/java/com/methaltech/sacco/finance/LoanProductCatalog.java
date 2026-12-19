package com.methaltech.sacco.finance;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Read-only, member-safe view over active loan products for a tenant.
 * Exposes only non-sensitive fields so the member portal can populate the
 * loan-application product dropdown without depending on finance-internal
 * entities or DTOs.
 */
@Service
public class LoanProductCatalog {

    private static final String LOAN_PRODUCT_TYPE = "loan";

    private final FinancialProductRepository repository;

    LoanProductCatalog(FinancialProductRepository repository) {
        this.repository = repository;
    }

    public List<LoanProductOption> activeLoanProducts(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            return List.of();
        }
        return repository.findByTenantIdAndProductTypeOrderByCodeAsc(tenantId, LOAN_PRODUCT_TYPE).stream()
                .filter(product -> product.getStatus() == null || "active".equalsIgnoreCase(product.getStatus()))
                .map(product -> new LoanProductOption(product.getId(), product.getCode(), product.getName()))
                .toList();
    }

    /**
     * Resolves a client-supplied id, code or display name to the tenant's canonical active product.
     * This keeps loan posting tied to the SACCO catalog while allowing clients to migrate from names
     * to stable product identifiers without accepting another tenant's product.
     */
    public Optional<LoanProductOption> resolveActiveLoanProduct(String tenantId, String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        String candidate = value.trim();
        return activeLoanProducts(tenantId).stream()
                .filter(product -> candidate.equalsIgnoreCase(product.id())
                        || candidate.equalsIgnoreCase(product.code())
                        || candidate.equalsIgnoreCase(product.name()))
                .findFirst();
    }

    public record LoanProductOption(String id, String code, String name) {
    }
}
