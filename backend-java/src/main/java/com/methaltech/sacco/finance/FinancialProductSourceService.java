package com.methaltech.sacco.finance;

import com.methaltech.sacco.member.MemberFundBalanceService;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
class FinancialProductSourceService {

    private static final Set<String> BASE_TRANSACTION_TYPES = Set.of(
            "savings_deposit", "share_purchase", "welfare_contribution", "loan_repayment", "withdrawal");

    private final FinancialProductRepository productRepository;

    FinancialProductSourceService(FinancialProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    boolean isActiveProductContribution(String tenantId, String transactionType) {
        String ledgerCode = MemberFundBalanceService.fundCodeForType(transactionType);
        return ledgerCode != null
                && productRepository.existsByTenantIdAndLedgerCodeIgnoreCaseAndStatusIgnoreCase(
                        tenantId, ledgerCode, "active");
    }

    String sourceTransactionType(String tenantId, String transactionType) {
        if (BASE_TRANSACTION_TYPES.contains(transactionType)) return transactionType;
        String ledgerCode = MemberFundBalanceService.fundCodeForType(transactionType);
        if (ledgerCode == null) return transactionType;
        return productRepository.findByTenantIdAndLedgerCodeIgnoreCase(tenantId, ledgerCode)
                .map(FinancialProduct::getProductType)
                .map(source -> switch (source) {
                    case "savings" -> "savings_deposit";
                    case "shares" -> "share_purchase";
                    case "welfare" -> "welfare_contribution";
                    default -> transactionType;
                })
                .orElse(transactionType);
    }
}
