package com.methaltech.sacco.finance;

import java.math.BigDecimal;
import java.time.Instant;
import lombok.Builder;

@Builder
record FinancialProductResponse(
        String id,
        String tenantId,
        String productType,
        String code,
        String ledgerCode,
        String name,
        BigDecimal contributionAmount,
        BigDecimal minimumBalance,
        BigDecimal interestRate,
        BigDecimal totalBalance,
        String status,
        String createdByUserId,
        Instant createdAt,
        Instant updatedAt) {

    static FinancialProductResponse from(FinancialProduct product) {
        return from(product, BigDecimal.ZERO);
    }

    static FinancialProductResponse from(FinancialProduct product, BigDecimal totalBalance) {
        return FinancialProductResponse.builder()
                .id(product.getId())
                .tenantId(product.getTenantId())
                .productType(product.getProductType())
                .code(product.getCode())
                .ledgerCode(product.getLedgerCode())
                .name(product.getName())
                .contributionAmount(product.getContributionAmount())
                .minimumBalance(product.getMinimumBalance())
                .interestRate(product.getInterestRate())
                .totalBalance(totalBalance == null ? BigDecimal.ZERO : totalBalance)
                .status(product.getStatus())
                .createdByUserId(product.getCreatedByUserId())
                .createdAt(product.getCreatedAt())
                .updatedAt(product.getUpdatedAt())
                .build();
    }
}
