package com.methaltech.sacco.identity;

import com.methaltech.sacco.notification.OnboardingNotificationService;
import com.methaltech.sacco.notification.OnboardingNotificationService.OnboardingDeliveryException;
import com.methaltech.sacco.security.PasswordHasher;
import com.methaltech.sacco.security.PhoneNumberNormalizer;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import java.security.SecureRandom;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffOnboardingService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(StaffOnboardingService.class);

    private final SecureRandom secureRandom = new SecureRandom();
    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final OnboardingNotificationService notificationService;
    private final TenantService tenantService;

    StaffOnboardingService(
            UserRepository userRepository,
            PasswordHasher passwordHasher,
            OnboardingNotificationService notificationService,
            TenantService tenantService) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
        this.notificationService = notificationService;
        this.tenantService = tenantService;
    }

    @Transactional
    public User createUser(
            String tenantId,
            String fullName,
            String email,
            String phone,
            String channel) {
        String temporaryPassword = temporaryPassword();
        User user = savePendingUser(tenantId, fullName, email, phone, channel, temporaryPassword);
        deliverToAvailableContacts(user, channel, temporaryPassword);
        user.markOnboardingSent();
        return userRepository.save(user);
    }

    public User createPendingSelfRegisteredUser(String tenantId, String fullName, String email, String phone) {
        return savePendingUser(tenantId, fullName, email, phone, "sms", UUID.randomUUID().toString());
    }

    @Async("notificationExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deliverSelfRegisteredUser(String userId) {
        User user = userRepository.findById(userId).orElseThrow();
        if (!"pending".equals(user.getOnboardingDeliveryStatus()) || !user.isPasswordResetRequired()) return;
        String temporaryPassword = temporaryPassword();
        PasswordHasher.PasswordHash password = passwordHasher.hash(temporaryPassword);
        user.setTemporaryPassword(password.hash(), password.salt(), "sms");
        deliverSelfRegistrationCredentials(user, temporaryPassword);
        user.markOnboardingSent();
        userRepository.save(user);
    }

    private void deliverSelfRegistrationCredentials(User user, String temporaryPassword) {
        // A self-registered official must prove access to the mandatory telephone at first sign-in.
        // Do not allow an optional email address to hide an SMS delivery failure.
        sendTemporaryPassword(user, "sms", user.getPhone(), temporaryPassword);
        if (user.getEmail() == null || user.getEmail().isBlank()) return;
        try {
            sendTemporaryPassword(user, "email", user.getEmail(), temporaryPassword);
        } catch (OnboardingDeliveryException failure) {
            log.warn("Optional onboarding email delivery failed for self-registered user {}", user.getId());
        }
    }

    private User savePendingUser(String tenantId, String fullName, String email,
                                 String phone, String channel, String temporaryPassword) {
        if (PhoneNumberNormalizer.loginVariants(phone).stream()
                .anyMatch(variant -> userRepository.existsByTenantIdAndPhone(tenantId, variant))) {
            throw new DataIntegrityViolationException("A staff account in this SACCO already uses that mobile number.");
        }
        PasswordHasher.PasswordHash password = passwordHasher.hash(temporaryPassword);
        User user = new User(
                "user_" + UUID.randomUUID(),
                tenantId,
                fullName,
                email,
                PhoneNumberNormalizer.normalizeUgandan(phone),
                password.hash(),
                password.salt(),
                "active");
        user.beginOnboarding(channel);
        userRepository.saveAndFlush(user);
        return user;
    }

    @Transactional
    User createDemoUser(
            String tenantId,
            String fullName,
            String email,
            String phone,
            String passwordValue) {
        PasswordHasher.PasswordHash password = passwordHasher.hash(passwordValue);
        return userRepository.save(new User(
                "user_" + UUID.randomUUID(),
                tenantId,
                fullName,
                email,
                phone,
                password.hash(),
                password.salt(),
                "active"));
    }

    @Transactional
    public User reissueTemporaryPassword(User user, String channel) {
        String temporaryPassword = temporaryPassword();
        PasswordHasher.PasswordHash password = passwordHasher.hash(temporaryPassword);
        user.setTemporaryPassword(password.hash(), password.salt(), channel);
        userRepository.save(user);
        sendTemporaryPassword(user, channel, user.onboardingRecipient(), temporaryPassword);
        user.markOnboardingSent();
        return userRepository.save(user);
    }

    private String temporaryPassword() {
        return String.format("%06d", secureRandom.nextInt(1_000_000));
    }

    private void deliverToAvailableContacts(User user, String preferred, String temporaryPassword) {
        String alternative = "sms".equals(preferred) ? "email" : "sms";
        String preferredRecipient = "sms".equals(preferred) ? user.getPhone() : user.getEmail();
        String alternativeRecipient = "sms".equals(alternative) ? user.getPhone() : user.getEmail();
        OnboardingDeliveryException preferredFailure = null;
        try {
            sendTemporaryPassword(user, preferred, preferredRecipient, temporaryPassword);
        } catch (OnboardingDeliveryException failure) {
            preferredFailure = failure;
        }
        boolean alternativeDelivered = false;
        if (alternativeRecipient != null && !alternativeRecipient.isBlank()) {
            try {
                sendTemporaryPassword(user, alternative, alternativeRecipient, temporaryPassword);
                alternativeDelivered = true;
            } catch (OnboardingDeliveryException failure) {
                log.warn("Staff onboarding delivery failed for user {} on {}", user.getId(), alternative);
            }
        }
        if (preferredFailure != null) {
            if (!alternativeDelivered) throw preferredFailure;
            log.warn("Staff onboarding delivery failed for user {} on {}", user.getId(), preferred);
            user.beginOnboarding(alternative);
        }
    }

    private void sendTemporaryPassword(User user, String channel, String recipient, String temporaryPassword) {
        if ("sms".equals(channel) && !PhoneNumberNormalizer.isUgandanMobile(recipient)) {
            throw new OnboardingDeliveryException("A valid Ugandan mobile number is required for staff SMS.");
        }
        TenantResponse tenant = tenantService.findById(user.getTenantId())
                .orElseThrow(() -> new IllegalStateException("User tenant was not found."));
        notificationService.sendTemporaryPassword(
                channel,
                recipient,
                user.getFullName(),
                tenant.name(),
                tenant.abbreviation(),
                temporaryPassword);
    }

}
