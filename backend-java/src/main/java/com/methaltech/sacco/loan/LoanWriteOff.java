package com.methaltech.sacco.loan;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "loan_write_offs")
public class LoanWriteOff {
    @Id private String id;
    private String tenantId;
    private String loanId;
    private BigDecimal amount;
    private String resolutionReference;
    private String reason;
    private String writtenOffByUserId;
    private Instant writtenOffAt;

    protected LoanWriteOff() {}

    LoanWriteOff(String id, String tenantId, String loanId, BigDecimal amount, String resolutionReference,
                 String reason, String writtenOffByUserId) {
        this.id = id;
        this.tenantId = tenantId;
        this.loanId = loanId;
        this.amount = amount;
        this.resolutionReference = resolutionReference;
        this.reason = reason;
        this.writtenOffByUserId = writtenOffByUserId;
        this.writtenOffAt = Instant.now();
    }

    public String getId() { return id; }
    public String getTenantId() { return tenantId; }
    public String getLoanId() { return loanId; }
    public BigDecimal getAmount() { return amount; }
    public String getResolutionReference() { return resolutionReference; }
    public String getReason() { return reason; }
    public String getWrittenOffByUserId() { return writtenOffByUserId; }
    public Instant getWrittenOffAt() { return writtenOffAt; }
}
