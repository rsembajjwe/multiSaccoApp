package com.methaltech.sacco.tenant;

import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.DefaultBranchProvisioningService;
import com.methaltech.sacco.finance.FundTypeProvisioningService;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.DefaultSaccoRoleProvisioningService;
import com.methaltech.sacco.notification.NotificationService;
import com.methaltech.sacco.subscription.Subscription;
import com.methaltech.sacco.subscription.SubscriptionRepository;
import com.methaltech.sacco.subscription.SubscriptionResponse;
import com.methaltech.sacco.subscription.SubscriptionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/v1/public/sacco-registrations")
class PublicSaccoRegistrationController {

    private final TenantRepository tenantRepository;
    private final SaccoProfileRepository saccoProfileRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionService subscriptionService;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final DefaultBranchProvisioningService defaultBranchProvisioningService;
    private final DefaultSaccoRoleProvisioningService defaultSaccoRoleProvisioningService;
    private final FundTypeProvisioningService fundTypeProvisioningService;
    private final OrganizationCodeGenerator organizationCodeGenerator;

    PublicSaccoRegistrationController(
            TenantRepository tenantRepository,
            SaccoProfileRepository saccoProfileRepository,
            SubscriptionRepository subscriptionRepository,
            SubscriptionService subscriptionService,
            AuditService auditService,
            NotificationService notificationService,
            DefaultBranchProvisioningService defaultBranchProvisioningService,
            DefaultSaccoRoleProvisioningService defaultSaccoRoleProvisioningService,
            FundTypeProvisioningService fundTypeProvisioningService,
            OrganizationCodeGenerator organizationCodeGenerator) {
        this.tenantRepository = tenantRepository;
        this.saccoProfileRepository = saccoProfileRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.subscriptionService = subscriptionService;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.defaultBranchProvisioningService = defaultBranchProvisioningService;
        this.defaultSaccoRoleProvisioningService = defaultSaccoRoleProvisioningService;
        this.fundTypeProvisioningService = fundTypeProvisioningService;
        this.organizationCodeGenerator = organizationCodeGenerator;
    }

    @PostMapping
    @Transactional
    ResponseEntity<?> registerSacco(@Valid @RequestBody PublicSaccoRegistrationRequest body, HttpServletRequest request) {
        organizationCodeGenerator.requireDistinctName(body.name(), null);
        String finalSaccoCode = organizationCodeGenerator.nextCode(body.name());

        Tenant tenant = new Tenant(
                "tenant_" + UUID.randomUUID(),
                body.name().trim(),
                finalSaccoCode,
                blankToDefault(body.registrationNo()),
                blankToDefault(body.district()),
                blankToDefault(body.country(), "Uganda"),
                blankToDefault(body.localeCode(), "en-UG"),
                blankToDefault(body.currencyCode(), "UGX").toUpperCase(),
                body.currencyDigits() == null ? 0 : body.currencyDigits(),
                LocalDate.now().plusYears(1),
                "starter");
        tenant.updateStatus("pending_self_registration");
        tenant = tenantRepository.save(tenant);
        fundTypeProvisioningService.seedDefaults(tenant.getId(), "user_platform_admin");
        defaultBranchProvisioningService.ensureMainBranch(
                tenant.getId(),
                tenant.getAbbreviation(),
                blankToDefault(body.district()),
                null);
        // The Chairperson is the SACCO administrator; provision the Chairperson role (full admin permissions)
        // rather than a separate "SACCO Administrator" role.
        defaultSaccoRoleProvisioningService.ensureOfficialRole(tenant.getId(), "chairperson", null);
        defaultSaccoRoleProvisioningService.ensureOfficialRole(tenant.getId(), "vice-chairperson", null);
        defaultSaccoRoleProvisioningService.ensureOfficialRole(tenant.getId(), "secretary", null);
        defaultSaccoRoleProvisioningService.ensureOfficialRole(tenant.getId(), "treasurer", null);
        SaccoProfile profile = saccoProfileRepository.save(new SaccoProfile(
                "profile_" + UUID.randomUUID(),
                tenant.getId(),
                tenant.getName(),
                "",
                "",
                tenant.getRegistrationNo(),
                address(body.district(), body.parish(), body.village(), body.memberRange()),
                "",
                blankToDefault(body.contactNumber()),
                ""));
        Subscription subscription = subscriptionRepository.save(subscriptionService.createInitialSubscription(
                tenant.getId(),
                "starter",
                false));
        String paymentReference = "MM-" + finalSaccoCode + "-" + System.currentTimeMillis() % 1_000_000;
        auditService.record(
                tenant.getId(),
                null,
                "Public SACCO registration submitted by " + tenant.getName(),
                "tenant",
                tenant.getId(),
                request.getRemoteAddr());
        notificationService.notifySaccoContact(
                tenant.getId(),
                "public_sacco_registration_received",
                "SACCO registration received",
                "Your Tereka Online SACCO registration was received. You have a 1-month free trial to explore the system. You can pay the subscription any time before the trial ends using reference " + paymentReference + ".",
                "tenant",
                tenant.getId(),
                blankToDefault(body.paymentPhone()).isBlank() ? profile.getPhone() : blankToDefault(body.paymentPhone()),
                profile.getEmail());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new PublicSaccoRegistrationResponse(
                TenantResponse.from(tenant),
                SubscriptionResponse.from(subscription),
                paymentReference,
                subscription.getAmount(),
                tenant.getCurrencyCode(),
                blankToDefault(body.paymentPhone()).isBlank() ? blankToDefault(body.contactNumber()) : blankToDefault(body.paymentPhone()),
                "trial_active",
                "Registration received. Your 1-month free trial is active — start using the system now and pay the subscription any time before the trial ends.")));
    }

    private String blankToDefault(String value) {
        return blankToDefault(value, "");
    }

    private String blankToDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private String address(String district, String parish, String village, String memberRange) {
        return "District: " + blankToDefault(district)
                + "; Parish: " + blankToDefault(parish)
                + "; Village: " + blankToDefault(village)
                + "; Member range: " + blankToDefault(memberRange);
    }

    record PublicSaccoRegistrationRequest(
            @NotBlank String name,
            String saccoCode,
            String registrationNo,
            @NotBlank String district,
            @NotBlank String parish,
            @NotBlank String village,
            String country,
            String localeCode,
            String currencyCode,
            Integer currencyDigits,
            @NotBlank String contactNumber,
            @NotBlank String memberRange,
            @NotBlank String paymentPhone) {
    }

    record PublicSaccoRegistrationResponse(
            TenantResponse tenant,
            SubscriptionResponse subscription,
            String paymentReference,
            java.math.BigDecimal paymentAmount,
            String currencyCode,
            String paymentPhone,
            String paymentStatus,
            String message) {
    }
}
