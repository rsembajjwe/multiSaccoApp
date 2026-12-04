package com.methaltech.sacco.tenant;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface TenantRepository extends JpaRepository<Tenant, String>, JpaSpecificationExecutor<Tenant> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select tenant from Tenant tenant where tenant.id = :id")
    Optional<Tenant> lockById(@org.springframework.data.repository.query.Param("id") String id);

    List<Tenant> findAllByOrderByNameAsc();
    Optional<Tenant> findByAbbreviationIgnoreCase(String abbreviation);
    boolean existsByAbbreviationIgnoreCase(String abbreviation);
    Optional<Tenant> findByRegistrationNoIgnoreCase(String registrationNo);
}
