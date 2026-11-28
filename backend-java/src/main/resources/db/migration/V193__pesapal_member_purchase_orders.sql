CREATE TABLE pesapal_member_purchase_orders (
    id VARCHAR(80) PRIMARY KEY,
    idempotency_key VARCHAR(160) NOT NULL UNIQUE,
    merchant_reference VARCHAR(50) NOT NULL UNIQUE,
    order_tracking_id VARCHAR(80) UNIQUE,
    tenant_id VARCHAR(80) NOT NULL REFERENCES tenants(id),
    beneficiary_member_id VARCHAR(80) REFERENCES members(id),
    member_subscription_id VARCHAR(80) REFERENCES member_subscriptions(id),
    purchase_type VARCHAR(40) NOT NULL,
    sms_count INTEGER,
    amount NUMERIC(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'UGX',
    redirect_url TEXT,
    status VARCHAR(40) NOT NULL,
    status_message VARCHAR(500),
    payment_method VARCHAR(80),
    confirmation_code VARCHAR(100),
    purchaser_type VARCHAR(20) NOT NULL,
    purchaser_id VARCHAR(80) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_pesapal_member_purchase_type CHECK (purchase_type IN ('member_subscription', 'member_sms', 'sacco_sms')),
    CONSTRAINT chk_pesapal_member_purchase_amount CHECK (amount > 0),
    CONSTRAINT chk_pesapal_member_purchase_sms CHECK (
        (purchase_type IN ('member_sms', 'sacco_sms') AND sms_count > 0)
        OR (purchase_type = 'member_subscription' AND sms_count IS NULL)
    )
);

CREATE INDEX idx_pesapal_member_purchase_tenant_created
    ON pesapal_member_purchase_orders (tenant_id, created_at DESC);

CREATE INDEX idx_pesapal_member_purchase_beneficiary
    ON pesapal_member_purchase_orders (beneficiary_member_id, created_at DESC);
