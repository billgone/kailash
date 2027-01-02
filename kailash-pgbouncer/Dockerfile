#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

FROM debian:trixie-slim AS build

RUN apt-get update && apt-get install -y --no-install-recommends \
    autoconf automake build-essential libc-ares-dev libevent-dev libssl-dev libtool pkg-config \
    && rm -rf /var/lib/apt/lists/*

ADD https://github.com/pgbouncer/pgbouncer/archive/refs/tags/pgbouncer_1_26_2.tar.gz /tmp/pgbouncer.tar.gz
RUN echo "a5a8d1e5e1073807d60f0c1850c3c4469dbb43c2c76b76e1eb55cb9cb2c1200b  /tmp/pgbouncer.tar.gz" | sha256sum -c - \
    && tar -xzf /tmp/pgbouncer.tar.gz -C /tmp
WORKDIR /tmp/pgbouncer-pgbouncer_1_26_2
RUN ./autogen.sh && ./configure && make -j$(nproc) pgbouncer

FROM debian:trixie-slim

RUN apt-get update && apt-get install -y --no-install-recommends \
    libcares2 libevent-2.1-7t64 libevent-openssl-2.1-7t64 libssl3t64 ca-certificates \
    postgresql-client \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --user-group postgres \
    && install -d -o postgres -g postgres -m 0750 /etc/pgbouncer \
    && install -d -o root -g root -m 0755 /opt/pgbouncer

COPY --from=build /tmp/pgbouncer-pgbouncer_1_26_2/pgbouncer /opt/pgbouncer/pgbouncer
COPY --from=build /tmp/pgbouncer-pgbouncer_1_26_2/COPYRIGHT /licenses/PgBouncer-COPYRIGHT
COPY entrypoint.sh /entrypoint.sh
COPY target/docker/LICENSE /licenses/LICENSE
RUN chmod 0555 /entrypoint.sh

USER postgres
EXPOSE 6432
ENTRYPOINT ["/entrypoint.sh"]
