#!/bin/sh
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

set -eu

if [ ! -s /data/kailash.acl ]; then
  printf 'user default on >%s ~* &* +@all\n' "${REDIS_ADMIN_PASSWORD}" > /data/kailash.acl
  chmod 600 /data/kailash.acl
fi
chown redis:redis /data /data/kailash.acl

exec docker-entrypoint.sh "$@"
