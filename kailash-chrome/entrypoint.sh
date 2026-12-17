#!/bin/sh
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

trap 'kill "$chrome_pid" "$nginx_pid" 2>/dev/null; exit 0' TERM INT

/usr/bin/chrome --headless --no-sandbox --disable-gpu --disable-dev-shm-usage \
  --remote-debugging-port=9221 --remote-debugging-address=127.0.0.1 \
  --user-data-dir=/data about:blank &
chrome_pid=$!

nginx -g 'daemon off;' &
nginx_pid=$!

wait "$chrome_pid"
