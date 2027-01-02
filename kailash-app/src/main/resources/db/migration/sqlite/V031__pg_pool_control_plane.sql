ALTER TABLE ka_instance ADD COLUMN capabilities TEXT;
ALTER TABLE ka_instance ADD COLUMN pool_capacity INTEGER;
ALTER TABLE ka_instance ADD COLUMN pool_warmup TEXT;
ALTER TABLE ka_instance ADD COLUMN pool_endpoint TEXT;
ALTER TABLE ka_instance ADD COLUMN pg_pool_size INTEGER;
ALTER TABLE ka_instance ADD COLUMN pg_worker_pool_size INTEGER;
ALTER TABLE ka_agent ADD COLUMN pool_empty_enabled BOOLEAN;
ALTER TABLE ka_agent ADD COLUMN pool_initialized_enabled BOOLEAN;
