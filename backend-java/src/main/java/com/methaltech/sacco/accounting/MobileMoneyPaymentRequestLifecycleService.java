package com.methaltech.sacco.accounting;

import org.springframework.stereotype.Service;

/** Keeps the member-visible payment request lifecycle aligned with posted ledger corrections. */
@Service
public class MobileMoneyPaymentRequestLifecycleService {

    private final MobileMoneyPaymentRequestRepository repository;

    MobileMoneyPaymentRequestLifecycleService(MobileMoneyPaymentRequestRepository repository) {
        this.repository = repository;
    }

    public boolean markReversed(
            String tenantId,
            String externalReference,
            String resourceType,
            String resourceId,
            String reason) {
        if (tenantId == null || externalReference == null || externalReference.isBlank()) return false;
        return repository.findLockedByTenantIdAndExternalReferenceIgnoreCase(tenantId, externalReference.trim())
                .map(request -> {
                    request.markReversed(resourceType, resourceId, reason);
                    repository.save(request);
                    return true;
                })
                .orElse(false);
    }
}
