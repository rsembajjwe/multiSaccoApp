package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class LoanProductCatalogTest {

    private final FinancialProductRepository repository = mock(FinancialProductRepository.class);
    private final LoanProductCatalog catalog = new LoanProductCatalog(repository);

    @Test
    void exposesOnlyActiveTenantLoanProductsAndResolvesCanonicalName() {
        FinancialProduct general = product("general", "GENERAL_LOAN", "General Loan", "active");
        FinancialProduct inactive = product("old", "OLD_LOAN", "Old Loan", "inactive");
        when(repository.findByTenantIdAndProductTypeOrderByCodeAsc("tenant_one", "loan"))
                .thenReturn(List.of(general, inactive));

        assertEquals(List.of(new LoanProductCatalog.LoanProductOption(
                "product_general", "GENERAL_LOAN", "General Loan")), catalog.activeLoanProducts("tenant_one"));
        assertEquals("General Loan", catalog.resolveActiveLoanProduct("tenant_one", "general_loan")
                .orElseThrow().name());
        assertEquals("General Loan", catalog.resolveActiveLoanProduct("tenant_one", "GENERAL LOAN")
                .orElseThrow().name());
        assertTrue(catalog.resolveActiveLoanProduct("tenant_one", "Old Loan").isEmpty());
    }

    @Test
    void blankTenantOrProductCannotResolve() {
        assertTrue(catalog.activeLoanProducts(" ").isEmpty());
        assertTrue(catalog.resolveActiveLoanProduct("tenant_one", " ").isEmpty());
    }

    private FinancialProduct product(String id, String code, String name, String status) {
        FinancialProduct product = new FinancialProduct(
                "product_" + id,
                "tenant_one",
                "loan",
                code,
                code.toLowerCase(),
                name,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                "chairperson_one");
        product.update(null, null, null, null, status);
        return product;
    }
}
