package com.methaltech.sacco.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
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
