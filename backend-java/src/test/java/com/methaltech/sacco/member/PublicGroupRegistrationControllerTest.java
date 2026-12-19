package com.methaltech.sacco.member;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.api.ApiResponse;
import com.methaltech.sacco.branch.Branch;
import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.tenant.OrganizationRegistrationService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class PublicGroupRegistrationControllerTest {

    private final OrganizationRegistrationService registrationService = mock(OrganizationRegistrationService.class);
    private final AuditService auditService = mock(AuditService.class);
    private final SaccoOfficialOnboardingService onboarding = mock(SaccoOfficialOnboardingService.class);
    private final com.methaltech.sacco.config.RateLimiter limits = mock(com.methaltech.sacco.config.RateLimiter.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final PublicGroupRegistrationController controller = new PublicGroupRegistrationController(
            registrationService, auditService, onboarding, limits,
            new com.methaltech.sacco.security.TokenGenerator());

    @BeforeEach
    void configureDefaults() {
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        Member chairperson = mock(Member.class);
        when(chairperson.getId()).thenReturn("member_chairperson");
        when(chairperson.getMembershipNo()).thenReturn("VIL-0001");
        when(onboarding.onboardSelfRegistered(
                anyString(), anyString(), anyString(), any(Branch.class), anyList()))
                .thenReturn(java.util.List.of(
                        chairperson, mock(Member.class), mock(Member.class), mock(Member.class)));
    }

    @Test
    void activatesTheOrganizationFromTheMemberAppsExactJsonContract() {
        Branch branch = mock(Branch.class);
        when(branch.getId()).thenReturn("branch_main");
        when(registrationService.register("Village Savers", "Kampala", "+256700000001", "", 40))
                .thenReturn(new OrganizationRegistrationService.Registration(
                        "tenant_village", "VIL", "Village Savers", branch, null,
                        40, java.math.BigDecimal.valueOf(5000), java.math.BigDecimal.valueOf(200000)));
        when(limits.tryAcquire(any(), org.mockito.ArgumentMatchers.anyInt(), any())).thenReturn(true);
        var body = new tools.jackson.databind.ObjectMapper().readValue("""
                {
                  "groupName": "Village Savers",
                  "address": "Kampala",
                  "expectedMemberCount": 40,
                  "chairman": {"fullName": "Chair", "phone": "0700000001"},
                  "secretary": {"fullName": "Secretary", "phone": "0700000002"},
                  "treasurer": {"fullName": "Treasurer", "phone": "0700000003"},
                  "viceChairPerson": {"fullName": "Vice chair", "phone": "0700000004"}
                }
                """, PublicGroupRegistrationController.GroupRegistrationRequest.class);
        ResponseEntity<?> response = controller.register(body, request);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        PublicGroupRegistrationController.GroupRegistrationResponse responseBody =
                (PublicGroupRegistrationController.GroupRegistrationResponse) ((ApiResponse<?>) response.getBody()).data();
        assertEquals("active", responseBody.status());
        assertEquals("member_chairperson", responseBody.memberId());
        assertEquals("VIL-0001", responseBody.reference());
        assertEquals(40, responseBody.expectedMemberCount());
        assertEquals(java.math.BigDecimal.valueOf(5000), responseBody.annualMemberPrice());
        assertEquals(java.math.BigDecimal.valueOf(200000), responseBody.estimatedAnnualSubscription());
        var ordered = org.mockito.Mockito.inOrder(onboarding, registrationService);
        ordered.verify(onboarding).onboardSelfRegistered(eq("tenant_village"), eq("VIL"), eq("Kampala"),
                eq(branch), org.mockito.ArgumentMatchers.argThat(inputs -> inputs.size() == 4
                        && inputs.stream().allMatch(official -> "sms".equals(official.deliveryChannel()))
                        && inputs.stream().allMatch(official -> official.email() == null || official.email().isBlank())
                        && inputs.stream().anyMatch(official -> "vice-chairperson".equals(official.office()))));
        ordered.verify(registrationService).activateSelfRegistered("tenant_village");
    }

    @Test
    void rejectsMissingViceChairpersonBeforeSavingAnyRecords() {
        assertError(controller.register(new PublicGroupRegistrationController.GroupRegistrationRequest(
                "Village Savers", "Kampala", 40, official("Chair", "0700000001", null),
                official("Secretary", "0700000002", null), official("Treasurer", "0700000003", null),
                null), request), "VICE_CHAIRPERSON_REQUIRED");
        org.mockito.Mockito.verifyNoInteractions(registrationService, onboarding);
    }

    @Test
    void rejectsDuplicateOfficialPhonesAndEmailsAfterNormalization() {
        PublicGroupRegistrationController.OfficialRequest chairman = official("Chair", "+256 700 000001", "CHAIR@example.com");
        PublicGroupRegistrationController.OfficialRequest samePhone = official("Secretary", "(0700) 000-001", "sec@example.com");
        PublicGroupRegistrationController.OfficialRequest treasurer = official("Treasurer", "+256700000003", "tre@example.com");
        assertError(controller.register(request(chairman, samePhone, treasurer), request),
                "DUPLICATE_GROUP_OFFICIAL");

        PublicGroupRegistrationController.OfficialRequest secretary = official("Secretary", "+256700000002", " chair@EXAMPLE.com ");
        assertError(controller.register(request(chairman, secretary, treasurer), request),
                "DUPLICATE_GROUP_OFFICIAL_EMAIL");
    }

    @Test
    void rejectsNonUgandanMobileNumbersBeforeProvisioning() {
        assertError(controller.register(request(
                official("Chair", "+256414123456", null),
                official("Secretary", "0700000002", null),
                official("Treasurer", "0700000003", null)), request), "INVALID_OFFICIAL_PHONE");
        org.mockito.Mockito.verifyNoInteractions(registrationService);
    }

    @Test
    void registersGroupOfficialsWithNormalizedContactsAndAudit() {
        Branch branch = mock(Branch.class);
        when(branch.getId()).thenReturn("branch_main");
        when(registrationService.register("Village Savers", "Kampala", "+256700000001", "chair@example.com", 40))
                .thenReturn(new OrganizationRegistrationService.Registration(
                        "tenant_village", "VIL", "Village Savers", branch, null,
                        40, java.math.BigDecimal.valueOf(5000), java.math.BigDecimal.valueOf(200000)));
        when(limits.tryAcquire(any(), org.mockito.ArgumentMatchers.anyInt(), any())).thenReturn(true);

        ResponseEntity<?> response = controller.register(request(
                official(" Chair Person ", "+256 700 000001", " CHAIR@example.com "),
                official(" Secretary ", "+256 700 000002", " SEC@example.com "),
                official(" Treasurer ", "+256 700 000003", " TRE@example.com ")), request);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        PublicGroupRegistrationController.GroupRegistrationResponse body =
                (PublicGroupRegistrationController.GroupRegistrationResponse) ((ApiResponse<?>) response.getBody()).data();
        assertEquals("VIL-0001", body.reference());
        assertEquals("VIL", body.organizationCode());
        assertEquals("active", body.status());
        verify(auditService).record(eq("tenant_village"), eq(null), any(), eq("tenant"),
                eq("tenant_village"), eq("127.0.0.1"));
    }

    private PublicGroupRegistrationController.GroupRegistrationRequest request(
            PublicGroupRegistrationController.OfficialRequest chairman,
            PublicGroupRegistrationController.OfficialRequest secretary,
            PublicGroupRegistrationController.OfficialRequest treasurer) {
        return new PublicGroupRegistrationController.GroupRegistrationRequest(
                "Village Savers", "Kampala", 40, chairman, secretary, treasurer,
                official("Vice chair", "0700000004", null));
    }

    private PublicGroupRegistrationController.OfficialRequest official(String name, String phone, String email) {
        return new PublicGroupRegistrationController.OfficialRequest(name, phone, email);
    }

    private void assertError(ResponseEntity<?> response, String code) {
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(code, ((ApiErrorResponse) response.getBody()).error().code());
    }
}
