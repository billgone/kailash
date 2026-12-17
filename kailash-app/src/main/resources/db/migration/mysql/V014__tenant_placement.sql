CREATE TABLE ka_tenant (
  tenant_id            VARCHAR(64)  NOT NULL,
  site_priority        TEXT         NULL,          -- JSON 数组，如 ["site-a","site-b"]；空/NULL = 不过滤站点
  provider_fallback    BIT(1)       NOT NULL DEFAULT 0,   -- 0=DISABLED 1=ENABLED
  provider_slot_quota  INT          NULL,          -- NULL = 不限
  created_at           DATETIME(6)  NOT NULL,
  updated_at           DATETIME(6)  NOT NULL,
  PRIMARY KEY (tenant_id)
);

ALTER TABLE ka_user     ADD COLUMN tenant_id VARCHAR(64) NULL;   -- NULL = ROOT/平台级与存量 AGENT 账号；USER 行回填 default
ALTER TABLE ka_user     ADD COLUMN agent_pool VARCHAR(16) NULL;  -- AGENT 账号专用：TENANT|PROVIDER；其余 NULL
ALTER TABLE ka_agent    ADD COLUMN tenant_id VARCHAR(64) NULL;   -- TENANT agent = 所属租户；PROVIDER/平台基础设施 = NULL
ALTER TABLE ka_agent    ADD COLUMN site VARCHAR(64) NULL;        -- TENANT agent 的站点标签；PROVIDER = NULL
ALTER TABLE ka_agent    ADD COLUMN pool VARCHAR(16) NOT NULL DEFAULT 'TENANT';
ALTER TABLE ka_agent    ADD COLUMN weight DOUBLE NOT NULL DEFAULT 1.0;
ALTER TABLE ka_instance ADD COLUMN tenant_id VARCHAR(64) NULL;   -- 归属租户（LOCAL=default）；回填
ALTER TABLE ka_instance ADD COLUMN site VARCHAR(64) NULL;        -- 实例所在站点（继承注册 agent）；LOCAL=NULL
ALTER TABLE ka_slot     ADD COLUMN tenant_id VARCHAR(64) NULL;   -- 按 owner 回填；新 slot 按请求者
ALTER TABLE ka_slot     ADD COLUMN site VARCHAR(64) NULL;        -- 分配到的站点（实例 site 快照）
ALTER TABLE ka_slot     ADD COLUMN provider BIT(1) NOT NULL DEFAULT 0;  -- 是否 PROVIDER 池交付

CREATE TABLE ka_affinity (
  tenant_id     VARCHAR(64)  NOT NULL,
  client_id     VARCHAR(128) NOT NULL,
  category      VARCHAR(64)  NOT NULL,
  agent_id      VARCHAR(64)  NOT NULL,
  instance_name VARCHAR(64)  NOT NULL,
  site          VARCHAR(64)  NULL,
  updated_at    DATETIME(6)  NOT NULL,
  PRIMARY KEY (tenant_id, client_id, category)
);
CREATE INDEX idx_ka_affinity_expiry ON ka_affinity(updated_at);

INSERT INTO ka_tenant (tenant_id, site_priority, provider_fallback, provider_slot_quota, created_at, updated_at)
VALUES ('tenant-default', NULL, 1, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6));

UPDATE ka_user SET tenant_id = 'tenant-default' WHERE role = 'USER';

UPDATE ka_instance SET tenant_id = 'tenant-default';

UPDATE ka_slot s
LEFT JOIN ka_user u ON s.owner = u.id
SET s.tenant_id = COALESCE(u.tenant_id, 'tenant-default');
