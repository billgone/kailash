#!/bin/sh
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

set -u

LOG=${LOG:-/var/log/hatchet/engine.log}
MAX_BYTES=${MAX_BYTES:-536870912}
KEEP=${KEEP:-7}
INTERVAL=${INTERVAL:-60}
ROTATIONS=0

log() {
  echo "$(date '+%Y-%m-%dT%H:%M:%S') [hatchet-log-rotate] $*"
}

file_size() {
  stat -c %s "$1" 2>/dev/null || echo 0
}

rotate_once() {
  if [ ! -f "$LOG" ]; then
    log "WARN target file missing: $LOG (this cycle skipped)"
    return 0
  fi
  size=$(file_size "$LOG")
  if [ "$size" -le "$MAX_BYTES" ]; then
    return 0
  fi
  ts=$(date +%Y%m%d-%H%M%S)
  dst="$LOG.$ts"
  log "rotating: size=$size threshold=$MAX_BYTES dst=$dst"
  if ! cp "$LOG" "$dst"; then
    log "ERROR cp failed: $LOG -> $dst (skipped, retry next cycle)"
    return 0
  fi
  if ! gzip -f "$dst"; then
    log "ERROR gzip failed: $dst (uncompressed copy kept)"
  fi
  if ! truncate -s 0 "$LOG"; then
    log "ERROR truncate failed: $LOG (engine fd state unknown — MANUAL intervention needed)"
    return 0
  fi
  ROTATIONS=$((ROTATIONS + 1))
  log "rotated: $size bytes -> $dst.gz ($(file_size "$dst.gz") bytes), $LOG truncated to $(file_size "$LOG")"
  kept=0
  pruned=0
  for f in $(ls -t "$LOG".*.gz 2>/dev/null); do
    [ -e "$f" ] || continue
    kept=$((kept + 1))
    if [ "$kept" -gt "$KEEP" ]; then
      if rm -f "$f"; then
        pruned=$((pruned + 1))
      else
        log "WARN prune failed: $f"
      fi
    fi
  done
  log "retention: kept=$kept pruned=$pruned (KEEP=$KEEP, rotations so far=$ROTATIONS)"
}

if [ "${1:-}" = "--once" ]; then
  log "one-shot mode: LOG=$LOG MAX_BYTES=$MAX_BYTES KEEP=$KEEP"
  rotate_once
  log "one-shot done: $LOG size=$(file_size "$LOG")"
  exit 0
fi

cycle=0
log "starting: LOG=$LOG MAX_BYTES=$MAX_BYTES KEEP=$KEEP INTERVAL=${INTERVAL}s initial_size=$(file_size "$LOG")"
while true; do
  cycle=$((cycle + 1))
  rotate_once
  log "heartbeat: cycle=$cycle size=$(file_size "$LOG") threshold=$MAX_BYTES rotations=$ROTATIONS"
  sleep "$INTERVAL"
done
