package com.methaltech.sacco.identity;

import com.methaltech.sacco.api.ApiErrorResponse;
import com.methaltech.sacco.security.TokenGenerator;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private static final Set<String> TREASURER_ONLY_PERMISSIONS = Set.of(
            "accounting:post",
            "savings-transfer:create");
    private static final Set<String> FUND_POSTING_PERMISSIONS = Set.of("transactions:create", "transactions:approve");
    private static final Set<String> SECRETARY_ONLY_PERMISSIONS = Set.of(
            "notifications:sms-manage");

    private final UserRepository userRepository;
    private final AuthSessionRepository authSessionRepository;
    private final TokenGenerator tokenGenerator;
    private final UserRoleRepository userRoleRepository;
    private final RoleRepository roleRepository;
    private final RolePermissionRepository rolePermissionRepository;

    AuthService(
            UserRepository userRepository,
            AuthSessionRepository authSessionRepository,
            TokenGenerator tokenGenerator,
            UserRoleRepository userRoleRepository,
            RoleRepository roleRepository,
            RolePermissionRepository rolePermissionRepository) {
        this.userRepository = userRepository;
        this.authSessionRepository = authSessionRepository;
        this.tokenGenerator = tokenGenerator;
        this.userRoleRepository = userRoleRepository;
        this.roleRepository = roleRepository;
        this.rolePermissionRepository = rolePermissionRepository;
    }

    public CurrentSession currentSession(String authorization) {
        String token = bearerToken(authorization);
        if (token == null) return null;
        return authSessionRepository
                .findByTokenHashAndRevokedAtIsNullAndExpiresAtAfter(tokenGenerator.hashToken(token), Instant.now())
                .flatMap(session -> userRepository.findById(session.getUserId())
                        .filter(user -> "active".equals(user.getStatus()))
                        .map(user -> new CurrentSession(session, user)))
                .orElse(null);
    }

    public ResponseEntity<ApiErrorResponse> authRequired() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiErrorResponse.of(401, "AUTH_REQUIRED", "A valid bearer token is required."));
    }

    public boolean isPlatform(User user) {
        return "tenant_platform".equals(user.getTenantId());
    }

    /** Looks up a staff user by id, e.g. to validate a member↔staff link. */
    public java.util.Optional<User> findUser(String userId) {
        if (userId == null || userId.isBlank()) return java.util.Optional.empty();
        return userRepository.findById(userId);
    }

    /** Staff users for a tenant, e.g. to populate a member↔staff link picker. */
    public java.util.List<User> tenantStaff(String tenantId) {
        return userRepository.findByTenantIdOrderByFullNameAsc(tenantId);
    }

    public boolean hasPermission(User user, String permissionId) {
        if (user == null || permissionId == null || permissionId.isBlank()) return false;
        if (!isPlatform(user) && TREASURER_ONLY_PERMISSIONS.contains(permissionId) && !isTreasurer(user)) {
            return false;
        }
        if (!isPlatform(user) && FUND_POSTING_PERMISSIONS.contains(permissionId) && !canPostSaccoFunds(user)) {
            return false;
        }
        if (!isPlatform(user) && SECRETARY_ONLY_PERMISSIONS.contains(permissionId) && !isSecretary(user)) {
            return false;
        }
        return permissionIds(user).contains(permissionId);
    }

    public boolean isTreasurer(User user) {
        return hasTenantRole(user, Set.of("treasurer", "sacco treasurer"));
    }

    public boolean canPostSaccoFunds(User user) {
        return hasTenantRole(user, Set.of("treasurer", "sacco treasurer", "secretary", "sacco secretary"));
    }

    public boolean canViewSaccoFinancialSummary(User user) {
        return hasTenantRole(user, Set.of(
                "chairperson", "sacco chairperson",
                "secretary", "sacco secretary",
                "treasurer", "sacco treasurer"));
    }

    public ResponseEntity<ApiErrorResponse> fundPostingOfficialRequired() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "FUND_POSTING_OFFICIAL_REQUIRED",
                        "Only the Treasurer or Secretary can post SACCO funds."));
    }

    public boolean isSecretary(User user) {
        return hasTenantRole(user, Set.of("secretary", "sacco secretary"));
    }

    public boolean isChairperson(User user) {
        return hasTenantRole(user, Set.of("chairperson", "sacco chairperson"));
    }

    public boolean canConfirmGovernanceResolution(User user) {
        return hasTenantRole(user, Set.of("chairperson", "sacco chairperson", "vice chairperson",
                "sacco vice chairperson", "vice-chairperson", "secretary", "sacco secretary",
                "treasurer", "sacco treasurer"));
    }

    private boolean hasTenantRole(User user, Set<String> acceptedNames) {
        if (user == null || isPlatform(user)) return false;
        Set<String> roleIds = userRoleRepository.findByIdUserIdAndTenantId(user.getId(), user.getTenantId()).stream()
                .map(userRole -> userRole.getId().getRoleId())
                .collect(Collectors.toSet());
        if (roleIds.isEmpty()) return false;
        return roleRepository.findAllById(roleIds).stream()
                .filter(role -> user.getTenantId().equals(role.getTenantId()))
                .map(Role::getName)
                .map(name -> name == null ? "" : name.trim().toLowerCase())
                .anyMatch(acceptedNames::contains);
    }

    public ResponseEntity<ApiErrorResponse> treasurerRequired() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(403, "TREASURER_REQUIRED", "Only the Treasurer can post SACCO funds."));
    }

    public ResponseEntity<ApiErrorResponse> secretaryRequired() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(
                        403,
                        "SECRETARY_REQUIRED",
                        "Only the Secretary can send or schedule SACCO SMS messages."));
    }

    public Set<String> permissionIds(User user) {
        if (user == null) return Set.of();
        var roleIds = userRoleRepository.findByIdUserIdAndTenantId(user.getId(), user.getTenantId()).stream()
                .map(userRole -> userRole.getId().getRoleId())
                .toList();
        if (roleIds.isEmpty()) return Set.of();
        return rolePermissionRepository.findByIdRoleIdIn(roleIds).stream()
                .map(rolePermission -> rolePermission.getId().getPermissionId())
                .collect(Collectors.toUnmodifiableSet());
    }

    public ResponseEntity<ApiErrorResponse> permissionRequired(String permissionId) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiErrorResponse.of(
                        403,
                        "PERMISSION_REQUIRED",
                        "The authenticated user needs permission " + permissionId + "."));
    }

    private String bearerToken(String authorization) {
        if (authorization == null || !authorization.toLowerCase().startsWith("bearer ")) return null;
        String token = authorization.substring(7).trim();
        return token.isBlank() ? null : token;
    }

    public record CurrentSession(AuthSession session, User user) {
    }
}
