package com.methaltech.sacco.tenant;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.time.LocalDate;
import org.springframework.data.jpa.repository.JpaRepository;

interface TenantKycDocumentRepository extends JpaRepository<TenantKycDocument, String> {
    List<TenantKycDocument> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<TenantKycDocument> findByTenantIdInOrderByTenantIdAscCreatedAtDesc(Collection<String> tenantIds);
    Optional<TenantKycDocument> findByIdAndTenantId(String id, String tenantId);
    List<TenantKycDocument> findByTenantIdAndDocumentTypeOrderByCreatedAtDesc(
            String tenantId, String documentType);
    boolean existsByTenantIdAndDocumentTypeAndContentSha256(
            String tenantId, String documentType, String contentSha256);
    List<TenantKycDocument> findByVerificationStatusAndExpiryDateBetween(
            String verificationStatus, LocalDate start, LocalDate end);
    boolean existsByTenantIdAndDocumentTypeAndVerificationStatus(
            String tenantId, String documentType, String verificationStatus);
    boolean existsByTenantIdAndDocumentTypeInAndVerificationStatus(
            String tenantId, Collection<String> documentTypes, String verificationStatus);
}
