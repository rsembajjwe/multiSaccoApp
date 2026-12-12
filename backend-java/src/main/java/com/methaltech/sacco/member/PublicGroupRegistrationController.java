package com.methaltech.sacco.member;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.config.RateLimiter;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.security.PasswordHasher;
import com.methaltech.sacco.security.PhoneNumberNormalizer;
import com.methaltech.sacco.security.TokenGenerator;
import com.methaltech.sacco.tenant.OrganizationRegistrationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/public/group-registrations")
class PublicGroupRegistrationController {

    private final MemberRepository memberRepository;
    private final GroupOfficialRepository groupOfficialRepository;
    private final OrganizationRegistrationService organizationRegistrationService;
    private final PasswordHasher passwordHasher;
    private final AuditService auditService;
    private final SaccoOfficialOnboardingService officialOnboarding;
    private final RateLimiter registrationLimits;
    private final TokenGenerator tokens;

    PublicGroupRegistrationController(
            MemberRepository memberRepository,
            GroupOfficialRepository groupOfficialRepository,
            OrganizationRegistrationService organizationRegistrationService,
            PasswordHasher passwordHasher,
            AuditService auditService,
            SaccoOfficialOnboardingService officialOnboarding,
            RateLimiter registrationLimits,
            TokenGenerator tokens) {
        this.memberRepository = memberRepository;
        this.groupOfficialRepository = groupOfficialRepository;
        this.organizationRegistrationService = organizationRegistrationService;
        this.passwordHasher = passwordHasher;
        this.auditService = auditService;
        this.officialOnboarding = officialOnboarding;
        this.registrationLimits = registrationLimits;
        this.tokens = tokens;
    }

    @GetMapping("/name-availability")
    ResponseEntity<?> nameAvailability(@RequestParam String name, HttpServletRequest request) {
        if (name.isBlank() || name.length() > 160) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(400, "INVALID_SACCO_NAME",
                    "Enter an organization name up to 160 characters."));
        }
        if (!registrationLimits.tryAcquire("group-name-check:" + request.getRemoteAddr(), 20, Duration.ofMinutes(1))) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(ApiErrorResponse.of(
                    429, "NAME_CHECK_RATE_LIMITED", "Please wait before checking another name."));
        }
        return ResponseEntity.ok(ApiResponse.of(java.util.Map.of("available", organizationRegistrationService.isNameAvailable(name))));
    }

    @PostMapping
    @Transactional
    ResponseEntity<?> register(
            @Valid @RequestBody GroupRegistrationRequest body,
            HttpServletRequest request) {
        if (body.viceChairperson() == null) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "VICE_CHAIRPERSON_REQUIRED", "Enter the Vice Chairperson before registering the SACCO."));
        }
        List<OfficialRequest> officials = List.of(body.chairman(), body.secretary(), body.treasurer(), body.viceChairperson());
        if (officials.stream().anyMatch(official -> !PhoneNumberNormalizer.isUgandanMobile(official.phone()))) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "INVALID_OFFICIAL_PHONE", "Enter a different active Ugandan mobile number for each official, such as 0772123456."));
        }
        String chairmanPhone = PhoneNumberNormalizer.normalizeUgandan(body.chairman().phone());
        Set<String> officialPhones = new HashSet<>();
        officials.forEach(official -> officialPhones.add(PhoneNumberNormalizer.normalizeUgandan(official.phone())));
        if (officialPhones.size() != officials.size()) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "DUPLICATE_GROUP_OFFICIAL", "Each group official must have a different contact number."));
        }
        List<String> suppliedEmails = officials.stream().map(official -> normalizeEmail(official.email()))
                .filter(email -> !email.isBlank()).toList();
        if (new HashSet<>(suppliedEmails).size() != suppliedEmails.size()) {
            return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                    400, "DUPLICATE_GROUP_OFFICIAL_EMAIL", "Each group official must have a different email address."));
        }
        if (!canRegister(request.getRemoteAddr(), officialPhones)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(ApiErrorResponse.of(
                    429, "REGISTRATION_RATE_LIMITED", "Too many registrations were attempted. Please try again later."));
        }

        OrganizationRegistrationService.Registration registration = organizationRegistrationService.register(
                body.groupName(),
                body.address(),
                chairmanPhone,
                normalizeEmail(body.chairman().email()));
        String tenantId = registration.tenantId();
        Branch branch = registration.branch();
        String memberId = "member_" + UUID.randomUUID();
        String membershipNo = registration.organizationCode() + "-0001";
        PasswordHasher.PasswordHash password = passwordHasher.hash(UUID.randomUUID().toString());
        Member group = memberRepository.save(new Member(
                memberId,
                tenantId,
                branch.getId(),
                membershipNo,
                body.groupName().trim(),
                "group",
                chairmanPhone,
                "",
                body.address().trim(),
                "",
                password.hash(),
                password.salt(),
                "active",
                "pending_verification",
                LocalDate.now()));

        List<String> roles = List.of("chairman", "secretary", "treasurer", "vice-chairperson");
        List<SaccoOfficialOnboardingService.OfficialInput> staff = new ArrayList<>();
        for (int index = 0; index < officials.size(); index++) {
            OfficialRequest official = officials.get(index);
            String office = roles.get(index);
            groupOfficialRepository.save(new GroupOfficial(
                    "official_" + UUID.randomUUID(),
                    tenantId,
                    group.getId(),
                    office,
                    official.fullName().trim(),
                    PhoneNumberNormalizer.normalizeUgandan(official.phone()),
                    normalizeEmail(official.email())));
            staff.add(new SaccoOfficialOnboardingService.OfficialInput(
                    "chairman".equals(office) ? "chairperson" : office,
                    official.fullName(), official.email(), official.phone(), "sms"));
        }
        officialOnboarding.onboardSelfRegistered(
                tenantId, registration.organizationCode(), body.address(), branch, staff);
        organizationRegistrationService.activateSelfRegistered(tenantId);

        auditService.record(
                tenantId,
                null,
                "Activated self-registered organization " + group.getFullName(),
                "member",
                group.getId(),
                request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(new GroupRegistrationResponse(
                group.getId(),
                membershipNo,
                registration.organizationCode(),
                "active",
                "Organization is active. The proprietor SMS account sends each official a temporary password to their active telephone; email is optional.")));
    }

    private boolean canRegister(String address, Set<String> phones) {
        Duration period = Duration.ofHours(1);
        return registrationLimits.tryAcquire("group-registration:ip:" + address, 5, period)
                && phones.stream().allMatch(phone -> registrationLimits.tryAcquire(
                        "group-registration:phone:" + tokens.hashToken(phone), 4, period))
                && registrationLimits.tryAcquire("group-registration:all", 30, period);
    }

    record GroupRegistrationRequest(
            @NotBlank @Size(max = 160) String groupName,
            @NotBlank @Size(max = 240) String address,
            @NotNull @Valid OfficialRequest chairman,
            @NotNull @Valid OfficialRequest secretary,
            @NotNull @Valid OfficialRequest treasurer,
            @JsonProperty("viceChairPerson") @JsonAlias("viceChairperson") @Valid OfficialRequest viceChairperson) {
    }

    record OfficialRequest(
            @NotBlank @Size(max = 160) String fullName,
            @NotBlank @Size(max = 40) String phone,
            @Email @Size(max = 160) String email) {
    }

    record GroupRegistrationResponse(
            String memberId,
            String reference,
            String organizationCode,
            String status,
            String message) {
    }

    private String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
