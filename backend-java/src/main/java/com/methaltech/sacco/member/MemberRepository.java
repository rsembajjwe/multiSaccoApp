package com.methaltech.sacco.member;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberRepository extends JpaRepository<Member, String> {

    interface TreasurerOverviewView {
        java.math.BigDecimal getTotalSavings();
        java.math.BigDecimal getTotalShares();
        java.math.BigDecimal getTotalWelfare();
        long getTotalMembers();
        long getMaleMembers();
        long getFemaleMembers();
    }

    @Query("""
            SELECT COALESCE(SUM(m.savingsBalance), 0) AS totalSavings,
                   COALESCE(SUM(m.sharesBalance), 0) AS totalShares,
                   COALESCE(SUM(m.welfareBalance), 0) AS totalWelfare,
                   COUNT(m) AS totalMembers,
                   COALESCE(SUM(CASE WHEN m.gender = 'male' THEN 1 ELSE 0 END), 0) AS maleMembers,
                   COALESCE(SUM(CASE WHEN m.gender = 'female' THEN 1 ELSE 0 END), 0) AS femaleMembers
            FROM Member m
            WHERE m.tenantId = :tenantId
              AND (m.memberType IS NULL OR LOWER(m.memberType) <> 'group')
            """)
    TreasurerOverviewView summarizeForTreasurer(@Param("tenantId") String tenantId);

    Optional<Member> findByIdAndTenantId(String id, String tenantId);
    List<Member> findByTenantIdInAndIdIn(List<String> tenantIds, List<String> ids);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select e from Member e where e.id = :id and e.tenantId = :tenantId")
    java.util.Optional<Member> lockWithdrawalMember(@org.springframework.data.repository.query.Param("id") String id, @org.springframework.data.repository.query.Param("tenantId") String tenantId);

    interface MemberKycCountView {
        String getTenantId();
        long getTotalMembers();
        long getVerifiedMembers();
        long getPendingMembers();
        long getRejectedMembers();
        long getExpiredMembers();
        long getEvidenceCompleteMembers();
    }

    @Query("""
            SELECT m.tenantId AS tenantId,
                   COUNT(m) AS totalMembers,
                   SUM(CASE WHEN m.kycStatus = 'verified'
                                   AND m.kycEvidenceBacked = true
                                   AND m.kycIndependentReviewConfirmed = true
                                   AND m.kycVerificationMethod = 'manual'
                                   AND m.kycPresenceMethod IN ('in_person', 'video')
                                   AND m.kycConsentConfirmed = true
                                   AND m.kycOriginalDocumentSeen = true
                                   AND m.kycIdentityDetailsMatch = true
                                   AND m.kycPhotoMatch = true
                              THEN 1 ELSE 0 END) AS verifiedMembers,
                   SUM(CASE WHEN m.kycStatus = 'pending_verification'
                                   OR (m.kycStatus = 'verified' AND (
                                       m.kycEvidenceBacked = false
                                       OR m.kycIndependentReviewConfirmed = false
                                       OR COALESCE(m.kycVerificationMethod, '') <> 'manual'
                                       OR COALESCE(m.kycPresenceMethod, '') NOT IN ('in_person', 'video')
                                       OR m.kycConsentConfirmed = false
                                       OR m.kycOriginalDocumentSeen = false
                                       OR m.kycIdentityDetailsMatch = false
                                       OR m.kycPhotoMatch = false))
                              THEN 1 ELSE 0 END) AS pendingMembers,
                   SUM(CASE WHEN m.kycStatus = 'rejected' THEN 1 ELSE 0 END) AS rejectedMembers,
                   SUM(CASE WHEN m.kycStatus = 'expired' THEN 1 ELSE 0 END) AS expiredMembers
                   , SUM(CASE WHEN TRIM(COALESCE(m.fullName, '')) <> ''
                                   AND (TRIM(COALESCE(m.phone, '')) <> '' OR TRIM(COALESCE(m.email, '')) <> '')
                                   AND (TRIM(COALESCE(m.nationalId, '')) <> '' OR m.kycEvidenceBacked = true)
                              THEN 1 ELSE 0 END) AS evidenceCompleteMembers
            FROM Member m
            GROUP BY m.tenantId
            """)
    List<MemberKycCountView> summarizeKycByTenant();

    List<Member> findAllByOrderByTenantIdAscMembershipNoAsc();
    @Query("select m.id from Member m where m.tenantId = :tenantId order by m.id")
    List<String> withdrawalMemberIds(@Param("tenantId") String tenantId);

    @Query("select m.id from Member m where m.tenantId = :tenantId and m.branchId in :branches order by m.id")
    List<String> withdrawalMemberIdsForBranches(@Param("tenantId") String tenantId,
            @Param("branches") List<String> branches);

    List<Member> findByTenantIdOrderByMembershipNoAsc(String tenantId);
    // One sample member for import templates (avoids loading the whole tenant).
    Optional<Member> findFirstByTenantIdOrderByMembershipNoAsc(String tenantId);
    // Lightweight id+name projection for member-name lookups (no PII/balances).
    @Query("SELECT m.id AS id, m.fullName AS fullName FROM Member m WHERE m.tenantId = :tenantId")
    List<MemberNameView> findNamesByTenantId(@Param("tenantId") String tenantId);
    @Query("SELECT m.id AS id, m.fullName AS fullName FROM Member m WHERE m.tenantId = :tenantId AND m.id IN :ids")
    List<MemberNameView> findNamesByTenantIdAndIds(@Param("tenantId") String tenantId,
            @Param("ids") List<String> ids);
    @Query("SELECT m.id AS id, m.fullName AS fullName FROM Member m WHERE m.id IN :ids")
    List<MemberNameView> findNamesByIds(@Param("ids") List<String> ids);
    @Query("SELECT m.id AS id, m.fullName AS fullName FROM Member m WHERE m.tenantId = :tenantId AND LOWER(m.status) = 'active'")
    List<MemberNameView> findActiveNamesByTenantId(@Param("tenantId") String tenantId);
    @Query("""
            SELECT m.id AS id, m.fullName AS fullName FROM Member m
            WHERE m.tenantId = :tenantId AND m.branchId IN :branches
              AND (:activeOnly = false OR LOWER(m.status) = 'active')
            """)
    List<MemberNameView> findNamesByTenantAndBranches(@Param("tenantId") String tenantId,
            @Param("branches") List<String> branches, @Param("activeOnly") boolean activeOnly);
    List<Member> findByTenantIdAndBranchIdInOrderByMembershipNoAsc(String tenantId, List<String> branchIds);
    @Query("SELECT m.id FROM Member m WHERE m.tenantId = :tenantId AND m.branchId IN :branchIds")
    List<String> findIdsByTenantIdAndBranchIdIn(@Param("tenantId") String tenantId, @Param("branchIds") List<String> branchIds);
    Page<Member> findByTenantId(String tenantId, Pageable pageable);
    Page<Member> findByTenantIdAndBranchIdIn(String tenantId, List<String> branchIds, Pageable pageable);

    @Query("""
            SELECT m FROM Member m
            WHERE m.tenantId = :tenantId
              AND LOWER(m.status) = 'active'
              AND (:branchScoped = false OR m.branchId IN :branchIds)
              AND (:guarantorOnly = false OR m.guarantorListingOptOut = false)
              AND (:excludeMemberId = '' OR m.id <> :excludeMemberId)
              AND (:search = '' OR
                   LOWER(CONCAT(COALESCE(m.membershipNo, ''), ' ', COALESCE(m.fullName, ''), ' ', COALESCE(m.phone, '')))
                   LIKE LOWER(CONCAT('%', :search, '%')))
            """)
    Page<Member> findLoanCandidates(
            @Param("tenantId") String tenantId,
            @Param("branchScoped") boolean branchScoped,
            @Param("branchIds") List<String> branchIds,
            @Param("guarantorOnly") boolean guarantorOnly,
            @Param("excludeMemberId") String excludeMemberId,
            @Param("search") String search,
            Pageable pageable);

    @Query("""
            SELECT m FROM Member m
            WHERE m.tenantId = :tenantId
              AND m.status = 'active'
              AND m.guarantorListingOptOut = false
              AND (LOWER(m.fullName) LIKE LOWER(CONCAT('%', :query, '%'))
                   OR LOWER(m.membershipNo) LIKE LOWER(CONCAT('%', :query, '%')))
            ORDER BY m.membershipNo ASC
            """)
    List<Member> searchGuarantorCandidates(@Param("tenantId") String tenantId, @Param("query") String query, Pageable pageable);
    @Query("""
            SELECT m FROM Member m
            WHERE LOWER(CONCAT(COALESCE(m.membershipNo, ''), ' ', COALESCE(m.fullName, ''), ' ', COALESCE(m.phone, ''), ' ', COALESCE(m.email, ''), ' ', COALESCE(m.kycStatus, ''), ' ', COALESCE(m.status, '')))
                  LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<Member> searchAll(@Param("search") String search, Pageable pageable);
    @Query("""
            SELECT m FROM Member m
            WHERE m.tenantId = :tenantId
              AND LOWER(CONCAT(COALESCE(m.membershipNo, ''), ' ', COALESCE(m.fullName, ''), ' ', COALESCE(m.phone, ''), ' ', COALESCE(m.email, ''), ' ', COALESCE(m.kycStatus, ''), ' ', COALESCE(m.status, '')))
                  LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<Member> searchByTenantId(@Param("tenantId") String tenantId, @Param("search") String search, Pageable pageable);
    @Query("""
            SELECT m FROM Member m
            WHERE m.tenantId = :tenantId
              AND m.branchId IN :branchIds
              AND LOWER(CONCAT(COALESCE(m.membershipNo, ''), ' ', COALESCE(m.fullName, ''), ' ', COALESCE(m.phone, ''), ' ', COALESCE(m.email, ''), ' ', COALESCE(m.kycStatus, ''), ' ', COALESCE(m.status, '')))
                  LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<Member> searchByTenantIdAndBranchIds(
            @Param("tenantId") String tenantId,
            @Param("branchIds") List<String> branchIds,
            @Param("search") String search,
            Pageable pageable);
    long countByTenantId(String tenantId);
    /**
     * Counts people covered by the SACCO subscription. A self-registration also creates one
     * organizational member record with member_type=group; that record is not a person and must
     * never increase the subscription invoice.
     */
    @Query("""
            SELECT COUNT(m) FROM Member m
            WHERE m.tenantId = :tenantId
              AND (m.memberType IS NULL OR LOWER(m.memberType) <> 'group')
            """)
    long countSubscriptionBillablePeopleByTenantId(@Param("tenantId") String tenantId);
    // Count of members with a usable phone number: the size of an "all members" SMS broadcast.
    @Query("SELECT COUNT(m) FROM Member m WHERE m.tenantId = :tenantId AND m.phone IS NOT NULL AND TRIM(m.phone) <> ''")
    long countSmsRecipientsByTenantId(@Param("tenantId") String tenantId);
    Optional<Member> findFirstByLinkedUserId(String linkedUserId);
    Optional<Member> findFirstByTenantIdAndLinkedUserId(String tenantId, String linkedUserId);
    boolean existsByTenantIdAndMembershipNoIgnoreCase(String tenantId, String membershipNo);
    // Targeted duplicate checks for member updates (avoid scanning all members).
    boolean existsByTenantIdAndIdNotAndPhoneIgnoreCase(String tenantId, String id, String phone);
    boolean existsByTenantIdAndIdNotAndPhoneIn(String tenantId, String id, List<String> phones);
    boolean existsByTenantIdAndIdNotAndEmailIgnoreCase(String tenantId, String id, String email);
    // Count of active members that sort before :membershipNo (case-insensitive),
    // i.e. a member's 1-based rank minus one in the paid-capacity ordering.
    @Query("SELECT COUNT(m) FROM Member m WHERE m.tenantId = :tenantId AND m.status = 'active' AND m.membershipNo IS NOT NULL AND LOWER(m.membershipNo) < LOWER(:membershipNo)")
    long countActiveMembersOrderedBefore(@Param("tenantId") String tenantId, @Param("membershipNo") String membershipNo);
    Optional<Member> findFirstByTenantIdAndMembershipNoIgnoreCase(String tenantId, String membershipNo);
    Optional<Member> findFirstByTenantIdAndMembershipNoIgnoreCaseOrTenantIdAndPhoneIgnoreCaseOrTenantIdAndEmailIgnoreCase(
            String membershipTenantId,
            String membershipNo,
            String phoneTenantId,
            String phone,
            String emailTenantId,
            String email);
    Optional<Member> findFirstByMembershipNoIgnoreCaseOrPhoneIgnoreCaseOrEmailIgnoreCase(
            String membershipNo,
            String phone,
            String email);
}
