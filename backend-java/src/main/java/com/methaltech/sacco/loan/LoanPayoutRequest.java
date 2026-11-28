package com.methaltech.sacco.loan;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "loan_payout_requests")
class LoanPayoutRequest {
    @Id private String id;
    private String tenantId;
    private String loanId;
    private BigDecimal amount;
    private String channel;
    private String destinationReference;
    private String idempotencyKey;
    private String status;
    private String providerReference;
    private String failureReason;
    private String initiatedByUserId;
    private String confirmedByUserId;
    private Instant initiatedAt;
    private Instant confirmedAt;

    protected LoanPayoutRequest() {}

    LoanPayoutRequest(String id, String tenantId, String loanId, BigDecimal amount, String channel,
                      String destinationReference, String idempotencyKey, String initiatedByUserId) {
        this.id = id;
        this.tenantId = tenantId;
        this.loanId = loanId;
        this.amount = amount;
        this.channel = channel;
        this.destinationReference = destinationReference;
        this.idempotencyKey = idempotencyKey;
        this.status = "initiated";
        this.initiatedByUserId = initiatedByUserId;
        this.initiatedAt = Instant.now();
    }

    void confirm(String userId, String providerReference) {
        this.status = "confirmed";
        this.confirmedByUserId = userId;
        this.providerReference = providerReference;
        this.confirmedAt = Instant.now();
    }

    String getChannel() { return channel; }
    String getDestinationReference() { return destinationReference; }
    String getIdempotencyKey() { return idempotencyKey; }
}
