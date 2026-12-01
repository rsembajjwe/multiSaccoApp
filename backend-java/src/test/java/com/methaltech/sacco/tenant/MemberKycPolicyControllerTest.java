package com.methaltech.sacco.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.AuthService;
import com.methaltech.sacco.identity.User;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class MemberKycPolicyControllerTest {
    private final AuthService auth = mock(AuthService.class);
    private final AuditService audit = mock(AuditService.class);
    private final SaccoSettingsService settings = mock(SaccoSettingsService.class);
    private final User user = mock(User.class);
    private final MemberKycPolicyController controller = new MemberKycPolicyController(auth, audit, settings);

    @Test
    void deniesPolicyChangesByOtherStaff() {
        when(auth.currentSession("staff")).thenReturn(new AuthService.CurrentSession(null, user));

        var result = controller.update("staff", new MemberKycPolicyController.UpdatePolicy(false, true),
                new MockHttpServletRequest());

        assertThat(result.getStatusCode().value()).isEqualTo(403);
        verifyNoInteractions(settings, audit);
    }

    @Test
    void chairpersonUpdatesOwnSaccoAndAuditsTheChange() {
        when(auth.currentSession("staff")).thenReturn(new AuthService.CurrentSession(null, user));
        when(auth.isChairperson(user)).thenReturn(true);
        when(user.getTenantId()).thenReturn("sacco_a");
        var policy = new SaccoSettingsService.MemberKycPolicy(false, true);
        when(settings.updateMemberKycPolicy("sacco_a", policy)).thenReturn(true);
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");

        var result = controller.update("staff", new MemberKycPolicyController.UpdatePolicy(false, true), request);

        assertThat(result.getStatusCode().value()).isEqualTo(200);
        verify(settings).updateMemberKycPolicy("sacco_a", policy);
        verify(audit).record("sacco_a", user, "Set member KYC required=false and NIN required=true",
                "member_kyc_policy", "sacco_a", "127.0.0.1");
    }
}
