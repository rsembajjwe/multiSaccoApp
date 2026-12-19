CREATE INDEX idx_subscriptions_tenant_latest ON subscriptions (tenant_id, created_at DESC, id DESC);
