CREATE TABLE pesapal_payment_orders (
    id VARCHAR(80) PRIMARY KEY,
    idempotency_key VARCHAR(160) NOT NULL,
    merchant_reference VARCHAR(50) NOT NULL,
    order_tracking_id VARCHAR(80),
    subscription_id VARCHAR(80) NOT NULL,
    tenant_id VARCHAR(80) NOT NULL,
    amount NUMERIC(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    redirect_url TEXT,
    status VARCHAR(40) NOT NULL,
    payment_method VARCHAR(40),
    confirmation_code VARCHAR(100),
    status_message VARCHAR(500),
    created_by_user_id VARCHAR(80) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_pesapal_order_subscription FOREIGN KEY (subscription_id) REFERENCES subscriptions(id),
    CONSTRAINT fk_pesapal_order_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id),
    CONSTRAINT fk_pesapal_order_creator FOREIGN KEY (created_by_user_id) REFERENCES users(id),
    CONSTRAINT uq_pesapal_order_idempotency UNIQUE (idempotency_key),
    CONSTRAINT uq_pesapal_order_merchant_reference UNIQUE (merchant_reference),
    CONSTRAINT uq_pesapal_order_tracking UNIQUE (order_tracking_id),
    CONSTRAINT chk_pesapal_order_amount CHECK (amount > 0),
    CONSTRAINT chk_pesapal_order_currency CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE INDEX idx_pesapal_order_tenant_created
    ON pesapal_payment_orders (tenant_id, created_at DESC);

CREATE INDEX idx_pesapal_order_subscription_created
    ON pesapal_payment_orders (subscription_id, created_at DESC);
