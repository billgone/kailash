\set ops_password `printf '%s' "$PG_OPS_PASSWORD"`
\set super_user `echo "${PG_SUPER_USER:-postgres}"`
SELECT format('CREATE ROLE kailash_ops LOGIN PASSWORD %L CREATEROLE', :'ops_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'kailash_ops') \gexec
SELECT current_database() AS db \gset
GRANT CREATE ON DATABASE :"db" TO kailash_ops WITH GRANT OPTION;
ALTER DEFAULT PRIVILEGES FOR ROLE :"super_user" IN SCHEMA public GRANT ALL ON TABLES TO kailash_ops;
ALTER DEFAULT PRIVILEGES FOR ROLE :"super_user" IN SCHEMA public GRANT ALL ON SEQUENCES TO kailash_ops;
CREATE EXTENSION IF NOT EXISTS ltree;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS hstore;
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS btree_gin;
