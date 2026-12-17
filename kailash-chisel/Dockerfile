#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

FROM debian:bookworm-slim

ARG TARGETARCH
COPY chisel-linux-${TARGETARCH} /usr/bin/chisel

COPY target/docker/LICENSE /licenses/LICENSE

USER nobody

EXPOSE 19100
ENTRYPOINT ["/usr/bin/chisel"]
