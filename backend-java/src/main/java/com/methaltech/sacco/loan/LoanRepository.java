package com.methaltech.sacco.loan;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;

public interface LoanRepository extends JpaRepository<Loan, String> {
    @Query("""
            SELECT COALESCE(SUM(l.balance), 0)
            FROM Loan l
            WHERE l.tenantId = :tenantId
              AND l.status IN :statuses
              AND l.balance > 0
            """)
    BigDecimal sumOutstandingBalanceByTenantIdAndStatuses(
            @Param("tenantId") String tenantId,
            @Param("statuses") Collection<String> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select loan from Loan loan where loan.id = :id")
    Optional<Loan> lockById(@Param("id") String id);

    List<Loan> findAllByOrderByTenantIdAscCreatedAtDesc();
    boolean existsByTenantIdAndApplicationSourceAndSignedFormReferenceIgnoreCase(
            String tenantId, String applicationSource, String signedFormReference);
    List<Loan> findByTenantIdOrderByCreatedAtDesc(String tenantId);

    List<Loan> findByMemberIdInAndStatusIn(Collection<String> memberIds, Collection<String> statuses);
    List<Loan> findByTenantIdInAndIdIn(Collection<String> tenantIds, Collection<String> ids);
    Page<Loan> findByTenantId(String tenantId, Pageable pageable);
    @Query("""
            SELECT l FROM Loan l
            WHERE l.tenantId = :tenantId
              AND l.memberId IN (
                SELECT m.id FROM Member m
                WHERE m.tenantId = :tenantId
                  AND m.branchId IN :branchIds
              )
            ORDER BY l.createdAt DESC
            """)
    List<Loan> findByTenantIdAndMemberBranchIds(
            @Param("tenantId") String tenantId,
            @Param("branchIds") List<String> branchIds);
    @Query("""
            SELECT l FROM Loan l
            WHERE l.tenantId = :tenantId
              AND l.memberId IN (
                SELECT m.id FROM Member m
                WHERE m.tenantId = :tenantId
                  AND m.branchId IN :branchIds
              )
            """)
    Page<Loan> findByTenantIdAndMemberBranchIds(
            @Param("tenantId") String tenantId,
            @Param("branchIds") List<String> branchIds,
            Pageable pageable);
    @Query("""
            SELECT l FROM Loan l
            WHERE LOWER(CONCAT(COALESCE(l.product, ''), ' ', COALESCE(l.status, ''), ' ', COALESCE(l.stage, ''), ' ', COALESCE(l.purpose, ''), ' ', COALESCE(l.channel, ''), ' ', COALESCE(l.memberId, '')))
                  LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<Loan> searchAll(@Param("search") String search, Pageable pageable);
    @Query("""
            SELECT l FROM Loan l
            WHERE l.tenantId = :tenantId
              AND LOWER(CONCAT(COALESCE(l.product, ''), ' ', COALESCE(l.status, ''), ' ', COALESCE(l.stage, ''), ' ', COALESCE(l.purpose, ''), ' ', COALESCE(l.channel, ''), ' ', COALESCE(l.memberId, '')))
                  LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<Loan> searchByTenantId(@Param("tenantId") String tenantId, @Param("search") String search, Pageable pageable);
    @Query("""
            SELECT l FROM Loan l
            WHERE l.tenantId = :tenantId
              AND l.memberId IN (
                SELECT m.id FROM Member m
                WHERE m.tenantId = :tenantId
                  AND m.branchId IN :branchIds
              )
              AND LOWER(CONCAT(COALESCE(l.product, ''), ' ', COALESCE(l.status, ''), ' ', COALESCE(l.stage, ''), ' ', COALESCE(l.purpose, ''), ' ', COALESCE(l.channel, ''), ' ', COALESCE(l.memberId, '')))
                  LIKE LOWER(CONCAT('%', :search, '%'))
            """)
    Page<Loan> searchByTenantIdAndMemberBranchIds(
            @Param("tenantId") String tenantId,
            @Param("branchIds") List<String> branchIds,
            @Param("search") String search,
            Pageable pageable);
    @Query("""
            SELECT l FROM Loan l
            WHERE (:allTenants = true OR l.tenantId = :tenantId)
              AND (:branchScoped = false OR EXISTS (
                SELECT m.id FROM Member m
                WHERE m.id = l.memberId
                  AND m.tenantId = l.tenantId
                  AND m.branchId IN :branchIds
              ))
              AND (:openOnly = false OR (l.status IN :openStatuses AND l.balance > 0))
              AND (:exactStatus = '' OR l.status = :exactStatus)
              AND (:search = ''
                OR LOWER(CONCAT(
                    COALESCE(l.product, ''), ' ', COALESCE(l.status, ''), ' ',
                    COALESCE(l.stage, ''), ' ', COALESCE(l.purpose, ''), ' ',
                    COALESCE(l.channel, ''), ' ', COALESCE(l.memberId, '')
                )) LIKE LOWER(CONCAT('%', :search, '%'))
                OR EXISTS (
                  SELECT searchedMember.id FROM Member searchedMember
                  WHERE searchedMember.id = l.memberId
                    AND searchedMember.tenantId = l.tenantId
                    AND LOWER(CONCAT(
                        COALESCE(searchedMember.fullName, ''), ' ',
                        COALESCE(searchedMember.membershipNo, '')
                    )) LIKE LOWER(CONCAT('%', :search, '%'))
                )
              )
            """)
    Page<Loan> searchRegister(
            @Param("tenantId") String tenantId,
            @Param("allTenants") boolean allTenants,
            @Param("branchScoped") boolean branchScoped,
            @Param("branchIds") List<String> branchIds,
            @Param("openOnly") boolean openOnly,
            @Param("openStatuses") Collection<String> openStatuses,
            @Param("exactStatus") String exactStatus,
            @Param("search") String search,
            Pageable pageable);
    List<Loan> findByMemberIdOrderByCreatedAtDesc(String memberId);
    List<Loan> findByTenantIdAndMemberIdOrderByCreatedAtAsc(String tenantId, String memberId);
    List<Loan> findByTenantIdAndMemberIdAndProductOrderByDisbursedAtDescCreatedAtDesc(String tenantId, String memberId, String product);
    boolean existsByTenantIdAndMemberIdAndProductAndAmountAndStatusIn(String tenantId, String memberId, String product, java.math.BigDecimal amount, List<String> statuses);
}
