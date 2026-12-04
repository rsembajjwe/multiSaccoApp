package com.methaltech.sacco.finance;

import com.methaltech.sacco.member.MemberFundBalanceService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class FinancialProductSourceService {

    private static final Set<String> BASE_TRANSACTION_TYPES = Set.of(
            "savings_deposit", "share_purchase", "welfare_contribution", "loan_repayment", "withdrawal");

    private final FinancialProductRepository productRepository;

    FinancialProductSourceService(FinancialProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    public Map<String, FundProduct> fundProducts(String tenantId) {
        Map<String, FundProduct> products = new HashMap<>();
        for (FinancialProduct product : productRepository.findByTenantIdOrderByProductTypeAscCodeAsc(tenantId)) {
            if (Set.of("savings", "shares", "welfare").contains(product.getProductType())) {
                products.putIfAbsent(product.getLedgerCode(), new FundProduct(product.getName(), product.getProductType()));
            }
        }
        return products;
    }

    public record FundProduct(String name, String category) {}

    public List<ContributionOption> contributionOptions(String tenantId) {
        return productRepository.findByTenantIdOrderByProductTypeAscCodeAsc(tenantId).stream()
                .filter(product -> "active".equalsIgnoreCase(product.getStatus()))
                .filter(product -> Set.of("savings", "shares", "welfare").contains(product.getProductType()))
                .filter(product -> product.getLedgerCode() != null && !product.getLedgerCode().isBlank())
                .map(product -> new ContributionOption(contributionPurpose(product.getLedgerCode()),
                        product.getName(), product.getProductType()))
                .filter(option -> MemberFundBalanceService.fundCodeForType(option.purpose()) != null)
                .distinct()
                .toList();
    }

    public record ContributionOption(String purpose, String name, String category) {}

    private static String contributionPurpose(String ledgerCode) {
        return switch (ledgerCode) {
            case "savings" -> "savings_deposit";
            case "shares" -> "share_purchase";
            default -> ledgerCode + "_contribution";
        };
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
