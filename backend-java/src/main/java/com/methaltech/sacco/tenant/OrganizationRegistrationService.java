package com.methaltech.sacco.tenant;

import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.branch.DefaultBranchProvisioningService;
import com.methaltech.sacco.finance.FundTypeProvisioningService;
import com.methaltech.sacco.identity.DefaultSaccoRoleProvisioningService;
import com.methaltech.sacco.subscription.Subscription;
import com.methaltech.sacco.subscription.SubscriptionRepository;
import com.methaltech.sacco.subscription.SubscriptionService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrganizationRegistrationService {

    public static final int MIN_EXPECTED_MEMBERS = 4;
    public static final int MAX_COMMUNITY_MEMBERS = 250;

    private final TenantRepository tenantRepository;
    private final SaccoProfileRepository saccoProfileRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionService subscriptionService;
    private final DefaultBranchProvisioningService branchProvisioningService;
    private final DefaultSaccoRoleProvisioningService roleProvisioningService;
    private final FundTypeProvisioningService fundTypeProvisioningService;
    private final OrganizationCodeGenerator codeGenerator;

    public OrganizationRegistrationService(
            TenantRepository tenantRepository,
            SaccoProfileRepository saccoProfileRepository,
            SubscriptionRepository subscriptionRepository,
            SubscriptionService subscriptionService,
            DefaultBranchProvisioningService branchProvisioningService,
            DefaultSaccoRoleProvisioningService roleProvisioningService,
            FundTypeProvisioningService fundTypeProvisioningService,
            OrganizationCodeGenerator codeGenerator) {
        this.tenantRepository = tenantRepository;
        this.saccoProfileRepository = saccoProfileRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.subscriptionService = subscriptionService;
        this.branchProvisioningService = branchProvisioningService;
        this.roleProvisioningService = roleProvisioningService;
        this.fundTypeProvisioningService = fundTypeProvisioningService;
        this.codeGenerator = codeGenerator;
    }

    @Transactional
    public Registration register(String name, String address, String phone, String email, int expectedMemberCount) {
        if (expectedMemberCount < MIN_EXPECTED_MEMBERS || expectedMemberCount > MAX_COMMUNITY_MEMBERS) {
            throw new IllegalArgumentException("Expected membership must be between 4 and 250 people.");
        }
        codeGenerator.requireDistinctName(name, null);
        String organizationCode = codeGenerator.nextCode(name);
        Tenant tenant = new Tenant(
                "tenant_" + UUID.randomUUID(),
                name.trim(),
                organizationCode,
                "",
                address.trim(),
                "Uganda",
                "en-UG",
                "UGX",
                0,
                LocalDate.now().plusYears(1),
                "community");
        tenant.updateStatus("pending_self_registration");
        tenant = tenantRepository.save(tenant);

        fundTypeProvisioningService.seedDefaults(tenant.getId(), "user_platform_admin");
        Branch branch = branchProvisioningService.ensureMainBranch(
                tenant.getId(), organizationCode, address, null);
        roleProvisioningService.ensureOfficialRole(tenant.getId(), "chairperson", null);
        roleProvisioningService.ensureOfficialRole(tenant.getId(), "secretary", null);
        roleProvisioningService.ensureOfficialRole(tenant.getId(), "treasurer", null);
        SaccoProfile profile = new SaccoProfile(
                "profile_" + UUID.randomUUID(),
                tenant.getId(),
                tenant.getName(),
                "",
                "",
                "",
                address.trim(),
                email.trim().toLowerCase(),
                phone.trim(),
                "");
        profile.updateExpectedMemberCount(expectedMemberCount);
        saccoProfileRepository.save(profile);
        Subscription subscription = subscriptionRepository.save(
                subscriptionService.createInitialSubscription(tenant.getId(), "community", false));
        BigDecimal annualMemberPrice = SubscriptionService.COMMUNITY_ANNUAL_MEMBER_PRICE;
        return new Registration(
                tenant.getId(),
                organizationCode,
                tenant.getName(),
                branch,
                subscription,
                expectedMemberCount,
                annualMemberPrice,
                annualMemberPrice.multiply(BigDecimal.valueOf(expectedMemberCount)));
    }

    public boolean isNameAvailable(String name) {
        return !codeGenerator.nameConflicts(name, null);
    }

    @Transactional
    public void activateSelfRegistered(String tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId).orElseThrow();
        if (!"pending_self_registration".equals(tenant.getStatus())) {
            throw new IllegalStateException("Only a pending self-registration can be activated.");
        }
        tenant.updateAllowedCollectionMode(CollectionMode.BANK_ONLY);
        tenant.updateCollectionActivation(false, true);
        tenant.updateStatus("active");
        tenantRepository.save(tenant);
        subscriptionRepository.findFirstByTenantIdOrderByCreatedAtDesc(tenantId)
                .map(subscriptionService::refreshBilling)
                .ifPresent(subscriptionRepository::save);
    }

    public record Registration(
            String tenantId,
            String organizationCode,
            String organizationName,
            Branch branch,
            Subscription subscription,
            int expectedMemberCount,
            BigDecimal annualMemberPrice,
            BigDecimal estimatedAnnualSubscription) {
    }
}
