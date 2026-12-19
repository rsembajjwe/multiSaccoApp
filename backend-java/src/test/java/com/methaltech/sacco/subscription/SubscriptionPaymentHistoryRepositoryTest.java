package com.methaltech.sacco.subscription;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

class SubscriptionPaymentHistoryRepositoryTest {
    @Test
    void paymentAndOrderReferenceSearchesStayWithinTheSelectedSacco() {
        var registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.url", "jdbc:h2:mem:subscription-payment-history;MODE=PostgreSQL")
                .applySetting("hibernate.hbm2ddl.auto", "create-drop")
                .build();
        try (var factory = new MetadataSources(registry).addAnnotatedClass(SubscriptionPayment.class)
                .addAnnotatedClass(PesapalPaymentOrder.class).buildMetadata().buildSessionFactory();
                var session = factory.openSession()) {
            var transaction = session.beginTransaction();
            session.persist(new SubscriptionPayment("pay-a", "sub-a", "sacco-a", BigDecimal.TEN,
                    "cash", "RECEIPT-A", Instant.now(), "admin"));
            session.persist(new SubscriptionPayment("pay-b", "sub-b", "sacco-b", BigDecimal.TEN,
                    "cash", "RECEIPT-B", Instant.now(), "admin"));
            var order = new PesapalPaymentOrder("order-a", "key-a", "MERCHANT-A",
                    "sub-a", "sacco-a", BigDecimal.TEN, "UGX", "admin");
            order.submitted("TRACK-A", null);
            session.persist(order);
            session.persist(new PesapalPaymentOrder("order-b", "key-b", "MERCHANT-B",
                    "sub-b", "sacco-b", BigDecimal.TEN, "UGX", "admin"));
            transaction.commit();

            var repositories = new JpaRepositoryFactory(session);
            var receipts = repositories.getRepository(SubscriptionPaymentRepository.class);
            var orders = repositories.getRepository(PesapalPaymentOrderRepository.class);
            var page = PageRequest.of(0, 20);
            assertEquals("pay-a", receipts.findByTenantIdAndExternalReferenceContainingIgnoreCase(
                    "sacco-a", "receipt", page).getContent().get(0).getId());
            assertEquals(0, receipts.findByTenantIdAndExternalReferenceContainingIgnoreCase(
                    "sacco-a", "receipt-b", page).getTotalElements());
            assertEquals("order-a", orders.findByTenantAndReference("sacco-a", "track-a", page).getContent().get(0).getId());
            assertEquals(0, orders.findByTenantAndReference("sacco-a", "merchant-b", page).getTotalElements());
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
