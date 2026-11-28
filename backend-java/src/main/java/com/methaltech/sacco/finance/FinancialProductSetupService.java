package com.methaltech.sacco.finance;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FinancialProductSetupService {

    private final FinancialProductRepository productRepository;
    private final FinancialProductSetupConfirmationRepository confirmationRepository;

    FinancialProductSetupService(
            FinancialProductRepository productRepository,
            FinancialProductSetupConfirmationRepository confirmationRepository) {
        this.productRepository = productRepository;
        this.confirmationRepository = confirmationRepository;
    }

    public boolean isConfirmed(String tenantId) {
        return tenantId != null && confirmationRepository.existsById(tenantId);
    }

    @Transactional
    public void confirm(String tenantId, String userId) {
        var products = productRepository.findByTenantIdOrderByProductTypeAscCodeAsc(tenantId).stream()
                .filter(product -> "active".equalsIgnoreCase(product.getStatus()))
                .toList();
        boolean hasFundProduct = products.stream()
                .anyMatch(product -> !"loan".equalsIgnoreCase(product.getProductType()));
        boolean hasLoanProduct = products.stream()
                .anyMatch(product -> "loan".equalsIgnoreCase(product.getProductType()));
        if (!hasFundProduct || !hasLoanProduct) {
            throw new IllegalStateException(
                    "Configure at least one active fund product and one active loan product before confirming setup.");
        }
        confirmationRepository.save(new FinancialProductSetupConfirmation(tenantId, userId));
    }
}
