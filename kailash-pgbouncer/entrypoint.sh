#!/bin/bash
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

set -euo pipefail
umask 077

: "${DATABASES_HOST:?DATABASES_HOST is required}"
: "${PGBOUNCER_AUTH_PASSWORD:?PGBOUNCER_AUTH_PASSWORD is required}"
: "${PGBOUNCER_ADMIN_PASSWORD:?PGBOUNCER_ADMIN_PASSWORD is required}"

DATABASES_PORT=${DATABASES_PORT:-5432}
DATABASES_DBNAME=${DATABASES_DBNAME:-kailash}
AUTH_USER=${AUTH_USER:-pgbouncer_auth}
PGBOUNCER_POOL_IDLE_TIMEOUT=${PGBOUNCER_POOL_IDLE_TIMEOUT:-60}
PGBOUNCER_SERVER_IDLE_TIMEOUT=${PGBOUNCER_SERVER_IDLE_TIMEOUT:-600}
PGBOUNCER_CONFIG_DIR=${PGBOUNCER_CONFIG_DIR:-/etc/pgbouncer}
PGBOUNCER_BIN=${PGBOUNCER_BIN:-/opt/pgbouncer/pgbouncer}

validate_plain_value() {
    local name=$1
    local value=$2
    if [[ ! "$value" =~ ^[A-Za-z0-9._-]+$ ]]; then
        printf 'ERROR: %s 只能包含字母、数字、点、下划线和连字符\n' "$name" >&2
        exit 1
    fi
}

validate_plain_value DATABASES_HOST "$DATABASES_HOST"
validate_plain_value DATABASES_DBNAME "$DATABASES_DBNAME"
validate_plain_value AUTH_USER "$AUTH_USER"

if [[ ! "$DATABASES_PORT" =~ ^[0-9]+$ ]] || (( ${#DATABASES_PORT} > 5 )); then
    printf 'ERROR: DATABASES_PORT 必须是 1-65535 的整数\n' >&2
    exit 1
fi
DATABASES_PORT=$((10#$DATABASES_PORT))
if (( DATABASES_PORT < 1 || DATABASES_PORT > 65535 )); then
    printf 'ERROR: DATABASES_PORT 必须是 1-65535 的整数\n' >&2
    exit 1
fi

if [[ ! "$PGBOUNCER_POOL_IDLE_TIMEOUT" =~ ^[0-9]+$ ]] \
    || (( ${#PGBOUNCER_POOL_IDLE_TIMEOUT} > 10 )); then
    printf 'ERROR: PGBOUNCER_POOL_IDLE_TIMEOUT 必须是最多 10 位的非负整数（秒）\n' >&2
    exit 1
fi
PGBOUNCER_POOL_IDLE_TIMEOUT=$((10#$PGBOUNCER_POOL_IDLE_TIMEOUT))

if [[ ! "$PGBOUNCER_SERVER_IDLE_TIMEOUT" =~ ^[0-9]+$ ]] \
    || (( ${#PGBOUNCER_SERVER_IDLE_TIMEOUT} > 10 )); then
    printf 'ERROR: PGBOUNCER_SERVER_IDLE_TIMEOUT 必须是最多 10 位的非负整数（秒）\n' >&2
    exit 1
fi
PGBOUNCER_SERVER_IDLE_TIMEOUT=$((10#$PGBOUNCER_SERVER_IDLE_TIMEOUT))

validate_password() {
    local name=$1
    local password=$2
    if [[ ! "$password" =~ ^[A-Za-z0-9._-]+$ ]]; then
        printf 'ERROR: %s 必须非空，且只能包含字母、数字、点、下划线和连字符\n' "$name" >&2
        exit 1
    fi
}

validate_password PGBOUNCER_AUTH_PASSWORD "$PGBOUNCER_AUTH_PASSWORD"
validate_password PGBOUNCER_ADMIN_PASSWORD "$PGBOUNCER_ADMIN_PASSWORD"

ini=$(cat <<EOF
[databases]
* = host=${DATABASES_HOST} dbname=${DATABASES_DBNAME} pool_size=10

[pgbouncer]
pool_mode = session
listen_addr = 0.0.0.0
listen_port = 6432
auth_type = scram-sha-256
auth_file = ${PGBOUNCER_CONFIG_DIR}/userlist.txt
auth_user = ${AUTH_USER}
auth_query = SELECT * FROM pgbouncer.user_lookup(\$1)
auth_dbname = ${DATABASES_DBNAME}
admin_users = pgbouncer_admin
max_prepared_statements = 200
server_reset_query = DISCARD ALL
autodb_idle_timeout = 3600
ignore_startup_parameters = extra_float_digits
track_extra_parameters = search_path,application_name,IntervalStyle,TimeZone
pool_idle_timeout = ${PGBOUNCER_POOL_IDLE_TIMEOUT}
server_idle_timeout = ${PGBOUNCER_SERVER_IDLE_TIMEOUT}
EOF
)

config_dir=$PGBOUNCER_CONFIG_DIR
ini_tmp=''
userlist_tmp=''
cleanup() {
    if [[ -n "$ini_tmp" ]]; then
        rm -f -- "$ini_tmp"
    fi
    if [[ -n "$userlist_tmp" ]]; then
        rm -f -- "$userlist_tmp"
    fi
}
trap cleanup EXIT

ini_tmp=$(mktemp "${config_dir}/pgbouncer.ini.XXXXXX")
userlist_tmp=$(mktemp "${config_dir}/userlist.txt.XXXXXX")
printf '%s\n' "$ini" > "$ini_tmp"
{
    printf '"%s" "%s"\n' "$AUTH_USER" "$PGBOUNCER_AUTH_PASSWORD"
    printf '"pgbouncer_admin" "%s"\n' "$PGBOUNCER_ADMIN_PASSWORD"
} > "$userlist_tmp"
chmod 0600 "$ini_tmp" "$userlist_tmp"
mv -f -- "$ini_tmp" "${config_dir}/pgbouncer.ini"
ini_tmp=''
mv -f -- "$userlist_tmp" "${config_dir}/userlist.txt"
userlist_tmp=''

printf '%s\n' '[pgbouncer] effective configuration (passwords redacted):'
printf '%s\n' "$ini"
printf '%s\n' '[pgbouncer] userlist.txt (passwords redacted):'
printf '"%s" "REDACTED"\n' "$AUTH_USER"
printf '"pgbouncer_admin" "REDACTED"\n'

exec "$PGBOUNCER_BIN" "${config_dir}/pgbouncer.ini"
