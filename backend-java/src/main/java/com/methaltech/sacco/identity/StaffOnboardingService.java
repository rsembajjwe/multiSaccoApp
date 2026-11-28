package com.methaltech.sacco.identity;

import com.methaltech.sacco.notification.OnboardingNotificationService;
import com.methaltech.sacco.security.PasswordHasher;
import com.methaltech.sacco.tenant.TenantResponse;
import com.methaltech.sacco.tenant.TenantService;
import java.security.SecureRandom;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffOnboardingService {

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
        PasswordHasher.PasswordHash password = passwordHasher.hash(temporaryPassword);
        User user = new User(
                "user_" + UUID.randomUUID(),
                tenantId,
                fullName,
                email,
                phone,
                password.hash(),
                password.salt(),
                "active");
        user.beginOnboarding(channel);
        userRepository.save(user);
        String recipient = user.onboardingRecipient();
        sendTemporaryPassword(user, channel, recipient, temporaryPassword);
        user.markOnboardingSent();
        return userRepository.save(user);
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

    private void sendTemporaryPassword(User user, String channel, String recipient, String temporaryPassword) {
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
