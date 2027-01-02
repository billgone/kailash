DO $$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'pgbouncer_auth') THEN
    CREATE ROLE pgbouncer_auth LOGIN PASSWORD 'kailash-pgbouncer-auth-it';
  END IF;
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'pgbouncer_admin') THEN
    CREATE ROLE pgbouncer_admin LOGIN PASSWORD 'kailash-pgbouncer-admin-it';
  END IF;
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'kailash_ops') THEN
    CREATE ROLE kailash_ops LOGIN CREATEROLE PASSWORD 'kailash-ops-it';
  END IF;
END
$$;
CREATE EXTENSION IF NOT EXISTS ltree;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS hstore;
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS btree_gin;
CREATE SCHEMA IF NOT EXISTS pgbouncer;
GRANT CREATE ON DATABASE kailash TO kailash_ops WITH GRANT OPTION;
ALTER DEFAULT PRIVILEGES FOR ROLE kailash IN SCHEMA public GRANT ALL ON TABLES TO kailash_ops;
ALTER DEFAULT PRIVILEGES FOR ROLE kailash IN SCHEMA public GRANT ALL ON SEQUENCES TO kailash_ops;
CREATE OR REPLACE FUNCTION pgbouncer.user_lookup(_username text)
RETURNS TABLE(username name, password text)
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog
AS $$
  SELECT rolname, rolpassword FROM pg_authid WHERE rolname = _username AND rolcanlogin
$$;
REVOKE ALL ON FUNCTION pgbouncer.user_lookup(text) FROM PUBLIC;
REVOKE ALL ON SCHEMA pgbouncer FROM PUBLIC;
GRANT USAGE ON SCHEMA pgbouncer TO pgbouncer_auth;
GRANT USAGE ON SCHEMA pgbouncer TO kailash_ops;
GRANT EXECUTE ON FUNCTION pgbouncer.user_lookup(text) TO pgbouncer_auth;
