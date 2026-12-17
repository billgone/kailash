#!/usr/bin/env bash
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

set -euo pipefail
: "${MINIO_URL:?set MINIO_URL, e.g. http://127.0.0.1:19000}"
: "${MINIO_ROOT_USER:?set MINIO_ROOT_USER}"
: "${MINIO_ROOT_PASSWORD:?set MINIO_ROOT_PASSWORD}"
: "${MINIO_OPS_PASSWORD:?set MINIO_OPS_PASSWORD (generated, >=8 chars as MinIO secret key)}"
MC=$(command -v mc || echo mc)
"${MC}" alias set kailash-ops-setup "${MINIO_URL}" "${MINIO_ROOT_USER}" "${MINIO_ROOT_PASSWORD}"
cat > /tmp/kailash-ops-policy.json <<'POLICY'
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["admin:CreateUser", "admin:DeleteUser", "admin:ListUsers", "admin:CreatePolicy", "admin:DeletePolicy", "admin:AttachUserOrGroupPolicy"],
      "Resource": ["arn:aws:s3:::*"]
    },
    {
      "Effect": "Allow",
      "Action": ["s3:*"],
      "Resource": ["arn:aws:s3:::kg-*", "arn:aws:s3:::kg-*/*"]
    },
    {
      "Effect": "Allow",
      "Action": ["s3:ListAllMyBuckets"],
      "Resource": ["arn:aws:s3:::*"]
    }
  ]
}
POLICY
if ! policy_out=$("${MC}" admin policy create kailash-ops-setup kailash-ops-policy /tmp/kailash-ops-policy.json 2>&1); then
  case "$policy_out" in
    *"already exist"*) echo "minio policy 已存在（幂等跳过）" ;;
    *)
      echo "$policy_out" >&2
      exit 1
      ;;
  esac
fi
"${MC}" admin user add kailash-ops-setup kailash_ops "${MINIO_OPS_PASSWORD}"
"${MC}" admin policy attach kailash-ops-setup kailash-ops-policy --user kailash_ops 2>/dev/null \
  || "${MC}" admin policy set kailash-ops-setup kailash-ops-policy user=kailash_ops
rm -f /tmp/kailash-ops-policy.json
echo "minio kailash_ops ready"
