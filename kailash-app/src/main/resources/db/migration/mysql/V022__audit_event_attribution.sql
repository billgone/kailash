ALTER TABLE ka_audit_event ADD COLUMN owner_user_id VARCHAR(64) NULL;
ALTER TABLE ka_audit_event ADD COLUMN tenant_id VARCHAR(64) NULL;
ALTER TABLE ka_audit_event ADD COLUMN agent_id VARCHAR(64) NULL;
ALTER TABLE ka_audit_event ADD COLUMN execution_pool VARCHAR(16) NULL;

CREATE INDEX idx_ka_audit_tenant ON ka_audit_event(tenant_id);
CREATE INDEX idx_ka_audit_agent ON ka_audit_event(agent_id);
CREATE INDEX idx_ka_audit_owner_time ON ka_audit_event(owner_user_id, occurred_at);
