package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class FinancialProductSetupServiceTest {

    private final FinancialProductRepository productRepository = mock(FinancialProductRepository.class);
    private final FinancialProductSetupConfirmationRepository confirmationRepository =
            mock(FinancialProductSetupConfirmationRepository.class);
    private final FinancialProductSetupService service =
            new FinancialProductSetupService(productRepository, confirmationRepository);

    @Test
    void confirmsOnlyWhenFundAndLoanProductsExist() {
        when(productRepository.findByTenantIdOrderByProductTypeAscCodeAsc("tenant_one"))
                .thenReturn(List.of(product("savings", "SCHOOL"), product("loan", "EMERGENCY")));

        service.confirm("tenant_one", "chairperson_one");

        verify(confirmationRepository).save(any(FinancialProductSetupConfirmation.class));
    }

    @Test
    void rejectsSetupWithoutLoanProduct() {
        when(productRepository.findByTenantIdOrderByProductTypeAscCodeAsc("tenant_one"))
                .thenReturn(List.of(product("savings", "SCHOOL")));

        assertThrows(IllegalStateException.class,
                () -> service.confirm("tenant_one", "chairperson_one"));
    }

    private FinancialProduct product(String type, String code) {
        return new FinancialProduct(
                "product_" + code,
                "tenant_one",
                type,
                code,
                code.toLowerCase(),
                code,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                "chairperson_one");
    }
}
