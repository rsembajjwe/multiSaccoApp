package com.methaltech.sacco.identity;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class OfficialStaffAccountService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OfficialStaffAccountService.class);

    private final StaffOnboardingService onboardingService;
    private final DefaultSaccoRoleProvisioningService roleProvisioningService;
    private final UserRoleRepository userRoleRepository;

    OfficialStaffAccountService(
            StaffOnboardingService onboardingService,
            DefaultSaccoRoleProvisioningService roleProvisioningService,
            UserRoleRepository userRoleRepository) {
        this.onboardingService = onboardingService;
        this.roleProvisioningService = roleProvisioningService;
        this.userRoleRepository = userRoleRepository;
    }

    @Transactional
    public User create(
            String tenantId,
            String office,
            String fullName,
            String email,
            String phone,
            String deliveryChannel,
            String createdByUserId) {
        User user = onboardingService.createUser(
                tenantId, fullName, email, phone, deliveryChannel);
        assignRole(tenantId, office, createdByUserId, user);
        return user;
    }

    @Transactional
    public User createForSelfRegistration(String tenantId, String office, String fullName, String email, String phone) {
        User user = onboardingService.createPendingSelfRegisteredUser(tenantId, fullName, email, phone);
        assignRole(tenantId, office, null, user);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    onboardingService.deliverSelfRegisteredUser(user.getId());
                } catch (RuntimeException failure) {
                    log.warn("Self-registration staff credentials were not delivered for user {}", user.getId());
                }
            }
        });
        return user;
    }

    private void assignRole(String tenantId, String office, String createdByUserId, User user) {
        String roleId = roleProvisioningService.ensureOfficialRole(tenantId, office, createdByUserId);
        if (!userRoleRepository.existsByIdUserIdAndIdRoleId(user.getId(), roleId)) {
            userRoleRepository.save(new UserRole(user.getId(), roleId, tenantId));
        }
    }
}
