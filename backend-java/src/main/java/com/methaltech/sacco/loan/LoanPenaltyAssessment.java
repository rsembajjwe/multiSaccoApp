package com.methaltech.sacco.loan;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "loan_penalty_assessments")
public class LoanPenaltyAssessment {
    @Id private String id;
    private String tenantId;
    private String loanId;
    private BigDecimal amount;
    private BigDecimal rate;
    private String reference;
    private String reason;
    private String assessedByUserId;
    private Instant assessedAt;

    protected LoanPenaltyAssessment() {}

    LoanPenaltyAssessment(String id, String tenantId, String loanId, BigDecimal amount, BigDecimal rate,
                          String reference, String reason, String assessedByUserId) {
        this.id = id;
        this.tenantId = tenantId;
        this.loanId = loanId;
        this.amount = amount;
        this.rate = rate;
        this.reference = reference;
        this.reason = reason;
        this.assessedByUserId = assessedByUserId;
        this.assessedAt = Instant.now();
    }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getLoanId() { return loanId; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getRate() { return rate; }
    public String getReference() { return reference; }
    public String getReason() { return reason; }
    public String getAssessedByUserId() { return assessedByUserId; }
    public Instant getAssessedAt() { return assessedAt; }
}
