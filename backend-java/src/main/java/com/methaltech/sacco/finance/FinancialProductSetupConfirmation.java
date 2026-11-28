package com.methaltech.sacco.finance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "financial_product_setup_confirmations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class FinancialProductSetupConfirmation {

    @Id
    @Column(name = "tenant_id")
    private String tenantId;

    @Column(name = "confirmed_by_user_id")
    private String confirmedByUserId;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    FinancialProductSetupConfirmation(String tenantId, String confirmedByUserId) {
        this.tenantId = tenantId;
        this.confirmedByUserId = confirmedByUserId;
        this.confirmedAt = Instant.now();
    }
}
