package com.methaltech.sacco.subscription;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubscriptionRepository extends JpaRepository<Subscription, String> {
    String CURRENT_SACCO_SUBSCRIPTIONS = """
            from Subscription s join Tenant t on t.id = s.tenantId
            where t.id <> 'tenant_platform'
              and not exists (
                select newer.id from Subscription newer where newer.tenantId = s.tenantId
                  and (newer.createdAt > s.createdAt or (newer.createdAt = s.createdAt and newer.id > s.id))
              )
            """;

    String FLEET_SEARCH = """
            and (:search = '' or locate(:search, lower(t.name)) > 0
              or locate(:search, lower(t.abbreviation)) > 0
              or locate(:search, lower(s.invoice)) > 0)
            and (:renewal = '' or
              (:renewal = 'expired' and (s.status = 'expired'
                or (s.status in ('active', 'trial') and s.expiry < :today)))
              or (:renewal = 'expiring' and s.status in ('active', 'trial')
                and s.expiry between :today and :warningEnd))
            """;

    @Query(value = """
            select s as subscription, t.name as saccoName, t.abbreviation as saccoCode
            """ + CURRENT_SACCO_SUBSCRIPTIONS + FLEET_SEARCH + " order by lower(t.name), t.id",
            countQuery = "select count(s) " + CURRENT_SACCO_SUBSCRIPTIONS + FLEET_SEARCH)
    Page<FleetEntry> findFleetPage(@Param("search") String search, @Param("renewal") String renewal,
            @Param("today") LocalDate today, @Param("warningEnd") LocalDate warningEnd, Pageable pageable);

    @Query("""
            select count(s) as accounts,
                coalesce(sum(case when s.status in ('active', 'trial')
                    and (s.expiry is null or s.expiry >= :today) then 1L else 0L end), 0L) as operating,
                coalesce(sum(case when s.amount > coalesce(s.paid, 0) then s.amount - coalesce(s.paid, 0)
                    else 0 end), 0) as balanceDue,
                coalesce(sum(s.billableMembers), 0L) as billableMembers
            """ + CURRENT_SACCO_SUBSCRIPTIONS)
    FleetTotals fleetTotals(@Param("today") LocalDate today);

    interface FleetEntry {
        Subscription getSubscription();
        String getSaccoName();
        String getSaccoCode();
    }

    interface FleetTotals {
        long getAccounts();
        long getOperating();
        BigDecimal getBalanceDue();
        long getBillableMembers();
    }

    List<Subscription> findAllByOrderByTenantIdAscCreatedAtDesc();
    List<Subscription> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    java.util.Optional<Subscription> findFirstByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<Subscription> findByTenantIdInOrderByTenantIdAscCreatedAtDesc(Collection<String> tenantIds);
    boolean existsByTenantIdAndStatus(String tenantId, String status);

    /** Active subscriptions whose expiry (plus grace) has fully lapsed — candidates to expire. */
    List<Subscription> findByStatusAndExpiryLessThan(String status, LocalDate date);

    /** Active subscriptions expiring within a pre-expiry window — candidates for a renewal reminder. */
    List<Subscription> findByStatusAndExpiryBetween(String status, LocalDate from, LocalDate to);

    /** Operating (active or trial) subscriptions past their grace window — candidates to expire. */
    List<Subscription> findByStatusInAndExpiryLessThan(Collection<String> statuses, LocalDate date);

    /** Operating (active or trial) subscriptions within a reminder window. */
    List<Subscription> findByStatusInAndExpiryBetween(Collection<String> statuses, LocalDate from, LocalDate to);
}
