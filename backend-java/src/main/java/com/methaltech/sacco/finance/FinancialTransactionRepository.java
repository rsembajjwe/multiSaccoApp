package com.methaltech.sacco.finance;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.time.Instant;

public interface FinancialTransactionRepository extends JpaRepository<FinancialTransaction, String> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select e from FinancialTransaction e where e.id = :id")
    java.util.Optional<FinancialTransaction> lockDecision(@org.springframework.data.repository.query.Param("id") String id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT t FROM FinancialTransaction t
            WHERE t.tenantId = :tenantId
              AND t.reference LIKE CONCAT(:referencePrefix, '%')
              AND t.originalTransactionId IS NULL
            ORDER BY t.createdAt ASC
            """)
    List<FinancialTransaction> lockSplitReceiptTransactions(
            @Param("tenantId") String tenantId,
            @Param("referencePrefix") String referencePrefix);

    List<FinancialTransaction> findAllByOrderByTenantIdAscCreatedAtDesc();

    boolean existsByTenantIdAndMemberIdAndTypeAndStatus(String tenantId, String memberId, String type, String status);

    java.util.Optional<FinancialTransaction> findByTenantIdAndMemberIdAndWithdrawalAuthorizationReference(
            String tenantId, String memberId, String withdrawalAuthorizationReference);

    List<FinancialTransaction> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<FinancialTransaction> findByTenantIdAndBranchIdInOrderByCreatedAtDesc(String tenantId, List<String> branchIds);
    Page<FinancialTransaction> findByTenantId(String tenantId, Pageable pageable);
    Page<FinancialTransaction> findByTenantIdAndBranchIdIn(String tenantId, List<String> branchIds, Pageable pageable);
    @Query("""
            SELECT t FROM FinancialTransaction t
            WHERE LOWER(CONCAT(COALESCE(t.reference, ''), ' ', COALESCE(t.externalPaymentReference, ''), ' ', COALESCE(t.type, ''), ' ', COALESCE(t.channel, ''), ' ', COALESCE(t.status, ''), ' ', COALESCE(t.narration, ''), ' ', COALESCE(t.memberId, '')))
                  LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<FinancialTransaction> searchAll(@Param("search") String search, Pageable pageable);
    @Query("""
            SELECT t FROM FinancialTransaction t
            WHERE t.tenantId = :tenantId
              AND LOWER(CONCAT(COALESCE(t.reference, ''), ' ', COALESCE(t.externalPaymentReference, ''), ' ', COALESCE(t.type, ''), ' ', COALESCE(t.channel, ''), ' ', COALESCE(t.status, ''), ' ', COALESCE(t.narration, ''), ' ', COALESCE(t.memberId, '')))
                  LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<FinancialTransaction> searchByTenantId(@Param("tenantId") String tenantId, @Param("search") String search, Pageable pageable);
    @Query("""
            SELECT t FROM FinancialTransaction t
            WHERE t.tenantId = :tenantId
              AND t.branchId IN :branchIds
              AND LOWER(CONCAT(COALESCE(t.reference, ''), ' ', COALESCE(t.externalPaymentReference, ''), ' ', COALESCE(t.type, ''), ' ', COALESCE(t.channel, ''), ' ', COALESCE(t.status, ''), ' ', COALESCE(t.narration, ''), ' ', COALESCE(t.memberId, '')))
                  LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<FinancialTransaction> searchByTenantIdAndBranchIds(
            @Param("tenantId") String tenantId,
            @Param("branchIds") List<String> branchIds,
            @Param("search") String search,
            Pageable pageable);
    @Query("""
            SELECT t FROM FinancialTransaction t
            WHERE (t.type IN ('savings_deposit', 'share_purchase', 'welfare_contribution')
                   OR LOWER(t.type) LIKE '%contribution')
              AND (:search = '' OR
                   LOWER(CONCAT(COALESCE(t.reference, ''), ' ', COALESCE(t.externalPaymentReference, ''), ' ', COALESCE(t.type, ''), ' ', COALESCE(t.channel, ''), ' ', COALESCE(t.status, ''), ' ', COALESCE(t.narration, ''), ' ', COALESCE(t.memberId, '')))
                       LIKE LOWER(CONCAT('%', :search, '%')))
            """)
    Page<FinancialTransaction> searchContributions(
            @Param("search") String search,
            Pageable pageable);
    @Query("""
            SELECT t FROM FinancialTransaction t
            WHERE t.tenantId = :tenantId
              AND (t.type IN ('savings_deposit', 'share_purchase', 'welfare_contribution')
                   OR LOWER(t.type) LIKE '%contribution')
              AND (:search = '' OR
                   LOWER(CONCAT(COALESCE(t.reference, ''), ' ', COALESCE(t.externalPaymentReference, ''), ' ', COALESCE(t.type, ''), ' ', COALESCE(t.channel, ''), ' ', COALESCE(t.status, ''), ' ', COALESCE(t.narration, ''), ' ', COALESCE(t.memberId, '')))
                       LIKE LOWER(CONCAT('%', :search, '%')))
            """)
    Page<FinancialTransaction> searchContributionsByTenantId(
            @Param("tenantId") String tenantId,
            @Param("search") String search,
            Pageable pageable);
    @Query("""
            SELECT t FROM FinancialTransaction t
            WHERE t.tenantId = :tenantId
              AND t.branchId IN :branchIds
              AND (t.type IN ('savings_deposit', 'share_purchase', 'welfare_contribution')
                   OR LOWER(t.type) LIKE '%contribution')
              AND (:search = '' OR
                   LOWER(CONCAT(COALESCE(t.reference, ''), ' ', COALESCE(t.externalPaymentReference, ''), ' ', COALESCE(t.type, ''), ' ', COALESCE(t.channel, ''), ' ', COALESCE(t.status, ''), ' ', COALESCE(t.narration, ''), ' ', COALESCE(t.memberId, '')))
                       LIKE LOWER(CONCAT('%', :search, '%')))
            """)
    Page<FinancialTransaction> searchContributionsByTenantIdAndBranchIds(
            @Param("tenantId") String tenantId,
            @Param("branchIds") List<String> branchIds,
            @Param("search") String search,
            Pageable pageable);
    List<FinancialTransaction> findByMemberIdAndStatusOrderByPostedAtAscCreatedAtAsc(String memberId, String status);

    List<FinancialTransaction> findByTenantIdAndMemberIdAndStatusOrderByPostedAtAscCreatedAtAsc(
            String tenantId, String memberId, String status);
    long countByTenantId(String tenantId);
    boolean existsByTenantIdAndReferenceIgnoreCase(String tenantId, String reference);
    boolean existsByTenantIdAndChannelAndExternalPaymentReferenceIgnoreCase(
            String tenantId, String channel, String externalPaymentReference);
    boolean existsByOriginalTransactionId(String originalTransactionId);

    @Query("""
            SELECT t FROM FinancialTransaction t
            WHERE t.status = 'pending_approval'
              AND (:tenantId IS NULL OR t.tenantId = :tenantId)
              AND (:channel IS NULL OR t.channel = :channel)
              AND (:search = '' OR
                   LOWER(CONCAT(COALESCE(t.reference, ''), ' ', COALESCE(t.externalPaymentReference, ''), ' ', COALESCE(t.type, ''), ' ', COALESCE(t.channel, ''), ' ', COALESCE(t.narration, ''), ' ', COALESCE(t.memberId, ''), ' ', COALESCE(t.tenantId, '')))
                       LIKE LOWER(CONCAT('%', :search, '%')) OR
                   EXISTS (SELECT m.id FROM Member m WHERE m.id = t.memberId AND LOWER(CONCAT(COALESCE(m.fullName, ''), ' ', COALESCE(m.membershipNo, ''))) LIKE LOWER(CONCAT('%', :search, '%'))) OR
                   EXISTS (SELECT tenant.id FROM Tenant tenant WHERE tenant.id = t.tenantId AND LOWER(CONCAT(COALESCE(tenant.name, ''), ' ', COALESCE(tenant.abbreviation, ''))) LIKE LOWER(CONCAT('%', :search, '%'))))
            """)
    Page<FinancialTransaction> findPlatformApprovalQueue(
            @Param("tenantId") String tenantId,
            @Param("channel") String channel,
            @Param("search") String search,
            Pageable pageable);

    long countByStatus(String status);
    long countByStatusAndChannel(String status, String channel);
    long countByStatusAndMakerUserIdNot(String status, String makerUserId);

    @Query("SELECT COALESCE(SUM(t.amount), 0) FROM FinancialTransaction t WHERE t.status = :status")
    BigDecimal sumAmountByStatus(@Param("status") String status);

    @Query("SELECT MIN(t.createdAt) FROM FinancialTransaction t WHERE t.status = :status")
    Instant oldestCreatedAtByStatus(@Param("status") String status);
}
