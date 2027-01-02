ALTER TABLE ka_instance ADD COLUMN capabilities TEXT NULL;
ALTER TABLE ka_instance ADD COLUMN pool_capacity INT NULL;
ALTER TABLE ka_instance ADD COLUMN pool_warmup TEXT NULL;
ALTER TABLE ka_instance ADD COLUMN pool_endpoint TEXT NULL;
ALTER TABLE ka_instance ADD COLUMN pg_pool_size INT NULL;
ALTER TABLE ka_instance ADD COLUMN pg_worker_pool_size INT NULL;
ALTER TABLE ka_agent ADD COLUMN pool_empty_enabled BOOL NULL;
ALTER TABLE ka_agent ADD COLUMN pool_initialized_enabled BOOL NULL;
