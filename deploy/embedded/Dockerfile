#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

ARG KAILASH_AGENT_IMAGE
ARG KAILASH_APP_IMAGE

FROM ${KAILASH_AGENT_IMAGE} AS plugins

RUN mkdir -p /tmp/embedded-plugins \
    && cd /tmp/embedded-plugins \
    && jar xf /app/app.jar BOOT-INF/lib \
    && find BOOT-INF/lib \
        \( -name 'kailash-plugin-pg-driver-*.jar' -o -name 'postgresql-*.jar' \) \
        -exec cp {} /tmp/embedded-plugins/ \; \
    && rm -rf BOOT-INF

FROM ${KAILASH_APP_IMAGE}

COPY --from=plugins /tmp/embedded-plugins/*.jar /plugins/
