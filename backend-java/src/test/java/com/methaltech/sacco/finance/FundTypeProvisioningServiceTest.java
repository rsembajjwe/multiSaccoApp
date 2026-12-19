package com.methaltech.sacco.finance;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FundTypeProvisioningServiceTest {

    @Mock
    private FundTypeRepository repository;

    @Mock
    private FinancialProductRepository productRepository;

    @Captor
    private ArgumentCaptor<FundType> fundCaptor;

    @Captor
    private ArgumentCaptor<FinancialProduct> productCaptor;

    @Test
    void seedsAllMandatorySystemFunds() {
        FundTypeProvisioningService service = new FundTypeProvisioningService(repository, productRepository);

        service.seedDefaults("tenant_new", "user_platform_admin");

        verify(repository, org.mockito.Mockito.times(3)).save(fundCaptor.capture());
        verify(productRepository, org.mockito.Mockito.times(4)).save(productCaptor.capture());
        org.assertj.core.api.Assertions.assertThat(fundCaptor.getAllValues())
                .extracting(FundType::getCode, FundType::getBasis, FundType::isSystem, FundType::isActive)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("savings", "savings", true, true),
                        org.assertj.core.groups.Tuple.tuple("shares", "shares", true, true),
                        org.assertj.core.groups.Tuple.tuple("welfare", "welfare", true, true));
        org.assertj.core.api.Assertions.assertThat(productCaptor.getAllValues())
                .extracting(FinancialProduct::getProductType, FinancialProduct::getCode,
                        FinancialProduct::getLedgerCode, FinancialProduct::getName)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("savings", "SAVINGS", "savings", "Ordinary Savings"),
                        org.assertj.core.groups.Tuple.tuple("shares", "SHARES", "shares", "Ordinary Shares"),
                        org.assertj.core.groups.Tuple.tuple("welfare", "WELFARE", "welfare", "General Welfare"),
                        org.assertj.core.groups.Tuple.tuple("loan", "GENERAL_LOAN", "general_loan", "General Loan"));
    }

    @Test
    void leavesExistingSystemFundsUntouched() {
        when(repository.existsByTenantIdAndCodeIgnoreCase(any(), any())).thenReturn(true);
        when(productRepository.existsByTenantIdAndLedgerCodeIgnoreCase(any(), any())).thenReturn(true);
        FundTypeProvisioningService service = new FundTypeProvisioningService(repository, productRepository);

        service.seedDefaults("tenant_existing", "user_platform_admin");

        verify(repository, never()).save(any());
        verify(productRepository, never()).save(any());
    }
}
