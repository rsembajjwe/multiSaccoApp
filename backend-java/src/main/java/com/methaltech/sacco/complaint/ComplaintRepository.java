package com.methaltech.sacco.complaint;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ComplaintRepository extends JpaRepository<Complaint, String> {
    List<Complaint> findAllByOrderByTenantIdAscCreatedAtDesc();
    List<Complaint> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    Page<Complaint> findAllByOrderByTenantIdAscCreatedAtDesc(Pageable pageable);
    Page<Complaint> findAllByStatusOrderByTenantIdAscCreatedAtDesc(String status, Pageable pageable);
    Page<Complaint> findByTenantIdOrderByCreatedAtDesc(String tenantId, Pageable pageable);
    Page<Complaint> findByTenantIdAndStatusOrderByCreatedAtDesc(String tenantId, String status, Pageable pageable);
    @Query("""
            SELECT c FROM Complaint c
            WHERE (:tenantId IS NULL OR c.tenantId = :tenantId)
              AND (:status IS NULL OR c.status = :status)
              AND (:branchScoped = false OR c.memberId IS NULL OR c.memberId IN :memberIds)
            ORDER BY c.tenantId ASC, c.createdAt DESC
            """)
    Page<Complaint> findVisiblePage(
            @Param("tenantId") String tenantId,
            @Param("status") String status,
            @Param("branchScoped") boolean branchScoped,
            @Param("memberIds") List<String> memberIds,
            Pageable pageable);
    List<Complaint> findByMemberIdOrderByCreatedAtDesc(String memberId);
    long countByTenantIdAndStatusNotIn(String tenantId, List<String> statuses);
}
