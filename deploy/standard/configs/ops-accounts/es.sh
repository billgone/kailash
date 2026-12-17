#!/usr/bin/env bash
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

set -euo pipefail
: "${ES_URL:?set ES_URL, e.g. http://127.0.0.1:19200}"
: "${ELASTIC_PASSWORD:?set ELASTIC_PASSWORD (instance admin)}"
: "${ES_OPS_PASSWORD:?set ES_OPS_PASSWORD (generated)}"
curl -fsS -u "elastic:${ELASTIC_PASSWORD}" -X PUT "${ES_URL}/_security/role/kailash_ops" \
  -H 'Content-Type: application/json' -d'{
    "cluster": ["monitor", "manage_security", "manage_index_templates"],
    "indices": [{"names": ["kg-*"], "privileges": ["all"]}]
  }' > /dev/null
curl -fsS -u "elastic:${ELASTIC_PASSWORD}" -X PUT "${ES_URL}/_security/user/kailash_ops" \
  -H 'Content-Type: application/json' -d"{\"password\":\"${ES_OPS_PASSWORD}\",\"roles\":[\"kailash_ops\"]}" > /dev/null
echo "es kailash_ops ready"
