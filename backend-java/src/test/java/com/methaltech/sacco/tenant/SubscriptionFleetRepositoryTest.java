package com.methaltech.sacco.tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.methaltech.sacco.subscription.Subscription;
import com.methaltech.sacco.subscription.SubscriptionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

class SubscriptionFleetRepositoryTest {
    @Test
    void pagesCurrentSubscriptionsBySaccoAndSearchesAllResults() {
        var registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.url", "jdbc:h2:mem:subscription-fleet;MODE=PostgreSQL")
                .applySetting("hibernate.hbm2ddl.auto", "create-drop")
                .build();
        try (var factory = new MetadataSources(registry).addAnnotatedClass(Tenant.class)
                .addAnnotatedClass(Subscription.class).buildMetadata().buildSessionFactory();
                var session = factory.openSession()) {
            var transaction = session.beginTransaction();
            session.persist(new Tenant("alpha", "Alpha Cooperative", "ALP", null, null, null, "community"));
            session.persist(new Tenant("beta", "Beta Cooperative", "BET", null, null, null, "community"));
            session.persist(new Tenant("tenant_platform", "Platform", "PLATFORM", null, null, null, "community"));
            session.persist(subscription("older", "alpha", "OLD-INVOICE", 20));
            session.persist(subscription("recent", "alpha", "INV-ALPHA", 4));
            session.persist(subscription("beta-current", "beta", "INV-BETA", 3));
            session.persist(subscription("platform-current", "tenant_platform", "INV-PLATFORM", 30));
            transaction.commit();

            var repository = new JpaRepositoryFactory(session).getRepository(SubscriptionRepository.class);
            var today = LocalDate.now();
            var first = repository.findFleetPage("", "", today, today.plusDays(30), PageRequest.of(0, 1));
            assertEquals(2, first.getTotalElements());
            assertEquals(List.of("recent"), first.map(row -> row.getSubscription().getId()).getContent());
            assertEquals(List.of("Beta Cooperative"),
                    repository.findFleetPage("", "", today, today.plusDays(30), PageRequest.of(1, 1))
                            .map(SubscriptionRepository.FleetEntry::getSaccoName).getContent());
            for (String term : List.of("beta cooperative", "bet", "inv-beta")) {
                assertEquals(1, repository.findFleetPage(term, "", today, today.plusDays(30), PageRequest.of(0, 20)).getTotalElements());
            }
            assertEquals(0, repository.findFleetPage("old-invoice", "", today, today.plusDays(30), PageRequest.of(0, 20)).getTotalElements());
            assertEquals(0, repository.findFleetPage("%", "", today, today.plusDays(30), PageRequest.of(0, 20)).getTotalElements());
            assertEquals(2, repository.findFleetPage("", "expiring", today, today.plusDays(30), PageRequest.of(0, 20)).getTotalElements());
            assertEquals(0, repository.findFleetPage("", "expired", today, today.plusDays(30), PageRequest.of(0, 20)).getTotalElements());
            var totals = repository.fleetTotals(today);
            assertEquals(2, totals.getAccounts());
            assertEquals(2, totals.getOperating());
            assertEquals(7, totals.getBillableMembers());
            assertEquals(0, BigDecimal.valueOf(35_000).compareTo(totals.getBalanceDue()));
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private static Subscription subscription(String id, String tenantId, String invoice, int members) {
        return new Subscription(id, tenantId, "community", "active", invoice, BigDecimal.valueOf(members * 5000L),
                BigDecimal.ZERO, members, members, BigDecimal.valueOf(5000), null, null, null, LocalDate.now().plusDays(15));
    }
}
