package com.methaltech.sacco.identity;

import com.methaltech.sacco.security.PasswordHasher;
import com.methaltech.sacco.security.PhoneNumberNormalizer;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class LinkedStaffCredentialVerifier {

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;

    LinkedStaffCredentialVerifier(UserRepository userRepository, PasswordHasher passwordHasher) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
    }

    public boolean matches(String linkedUserId, String tenantId, String password) {
        if (linkedUserId == null || linkedUserId.isBlank()
                || tenantId == null || tenantId.isBlank()
                || password == null || password.isBlank()) {
            return false;
        }

        return userRepository.findById(linkedUserId)
                .filter(user -> tenantId.equals(user.getTenantId()))
                .filter(user -> isEligible(user, password))
                .isPresent();
    }

    public Optional<String> findMatchingUserId(String tenantId, String identifier, String password) {
        if (tenantId == null || tenantId.isBlank()
                || identifier == null || identifier.isBlank()
                || password == null || password.isBlank()) {
            return Optional.empty();
        }

        Set<String> variants = new LinkedHashSet<>(PhoneNumberNormalizer.loginVariants(identifier));
        variants.add(identifier.trim());
        for (String variant : variants) {
            Optional<User> candidate = userRepository.findByTenantIdAndEmailIgnoreCase(tenantId, variant)
                    .or(() -> userRepository.findByTenantIdAndPhone(tenantId, variant));
            if (candidate.filter(user -> isEligible(user, password)).isPresent()) {
                return candidate.map(User::getId);
            }
        }
        return Optional.empty();
    }

    private boolean isEligible(User user, String password) {
        return "active".equals(user.getStatus())
                && !user.isPasswordResetRequired()
                && !user.isMfaEnabled()
                && passwordHasher.matches(password, user.getPasswordSalt(), user.getPasswordHash());
    }
}
