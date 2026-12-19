package com.methaltech.sacco.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FinancialProductSourceServiceTest {

    @Mock
    private FinancialProductRepository repository;

    @Test
    void listsNamedAndDefaultContributionsUnderTheSavingsSource() {
        FinancialProduct school = savingsProduct("school", "School Fees");
        FinancialProduct development = savingsProduct("development", "Development");
        FinancialProduct defaultSavings = savingsProduct("savings", "General Savings");
        when(repository.findByTenantIdOrderByProductTypeAscCodeAsc("tenant_hoima"))
                .thenReturn(List.of(school, development, defaultSavings));

        assertThat(new FinancialProductSourceService(repository).contributionOptions("tenant_hoima"))
                .containsExactly(
                        new FinancialProductSourceService.ContributionOption("school_contribution", "School Fees", "savings"),
                        new FinancialProductSourceService.ContributionOption("development_contribution", "Development", "savings"),
                        new FinancialProductSourceService.ContributionOption("savings_deposit", "General Savings", "savings"));
    }

    private FinancialProduct savingsProduct(String code, String name) {
        return new FinancialProduct("product_" + code, "tenant_hoima", "savings", code, code,
                name, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "user_hoima_treasurer");
    }

    @Test
    void mapsSavingsProductContributionToParentSavingsSource() {
        FinancialProduct product = new FinancialProduct(
                "product_school",
                "tenant_hoima",
                "savings",
                "SCHOOL",
                "school",
                "School Fees",
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                "user_hoima_treasurer");
        when(repository.findByTenantIdAndLedgerCodeIgnoreCase("tenant_hoima", "school"))
                .thenReturn(Optional.of(product));

        FinancialProductSourceService service = new FinancialProductSourceService(repository);

        assertThat(service.sourceTransactionType("tenant_hoima", "school_contribution"))
                .isEqualTo("savings_deposit");
        assertThat(service.sourceTransactionType("tenant_hoima", "share_purchase"))
                .isEqualTo("share_purchase");
    }
}
