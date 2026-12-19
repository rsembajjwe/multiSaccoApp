package com.methaltech.sacco.tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.branch.DefaultBranchProvisioningService;
import com.methaltech.sacco.finance.FundTypeProvisioningService;
import com.methaltech.sacco.identity.DefaultSaccoRoleProvisioningService;
import com.methaltech.sacco.subscription.SubscriptionRepository;
import com.methaltech.sacco.subscription.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class OrganizationRegistrationServiceTest {

    @Test
    void selfRegistrationProvisionsMandatoryFundSourcesForTheNewTenant() {
        TenantRepository tenantRepository = mock(TenantRepository.class);
        SaccoProfileRepository profileRepository = mock(SaccoProfileRepository.class);
        SubscriptionRepository subscriptionRepository = mock(SubscriptionRepository.class);
        SubscriptionService subscriptionService = mock(SubscriptionService.class);
        DefaultBranchProvisioningService branchProvisioning = mock(DefaultBranchProvisioningService.class);
        DefaultSaccoRoleProvisioningService roleProvisioning = mock(DefaultSaccoRoleProvisioningService.class);
        FundTypeProvisioningService fundProvisioning = mock(FundTypeProvisioningService.class);
        OrganizationCodeGenerator codeGenerator = mock(OrganizationCodeGenerator.class);
        when(codeGenerator.nextCode("Village Savers")).thenReturn("VIL");
        when(tenantRepository.save(any(Tenant.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrganizationRegistrationService service = new OrganizationRegistrationService(
                tenantRepository,
                profileRepository,
                subscriptionRepository,
                subscriptionService,
                branchProvisioning,
                roleProvisioning,
                fundProvisioning,
                codeGenerator);

        OrganizationRegistrationService.Registration registration = service.register(
                "Village Savers", "Kampala", "+256700000001", "", 40);

        assertEquals("VIL", registration.organizationCode());
        assertEquals(40, registration.expectedMemberCount());
        assertEquals(new java.math.BigDecimal("200000"), registration.estimatedAnnualSubscription());
        InOrder provisioningOrder = inOrder(tenantRepository, fundProvisioning, branchProvisioning);
        provisioningOrder.verify(tenantRepository).save(any(Tenant.class));
        provisioningOrder.verify(fundProvisioning).seedDefaults(eq(registration.tenantId()), eq("user_platform_admin"));
        provisioningOrder.verify(branchProvisioning).ensureMainBranch(
                eq(registration.tenantId()), eq("VIL"), eq("Kampala"), eq(null));
        verify(roleProvisioning).ensureOfficialRole(registration.tenantId(), "chairperson", null);
        verify(roleProvisioning).ensureOfficialRole(registration.tenantId(), "secretary", null);
        verify(roleProvisioning).ensureOfficialRole(registration.tenantId(), "treasurer", null);
        verify(subscriptionService).createInitialSubscription(registration.tenantId(), "community", false);
        org.mockito.ArgumentCaptor<SaccoProfile> profile = org.mockito.ArgumentCaptor.forClass(SaccoProfile.class);
        verify(profileRepository).save(profile.capture());
        assertEquals(40, profile.getValue().getExpectedMemberCount());
    }
}
