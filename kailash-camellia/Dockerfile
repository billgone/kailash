#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

FROM bellsoft/liberica-openjdk-debian:25

ENV JAVA_TOOL_OPTIONS=-XX:-UseBASE64Intrinsics

WORKDIR /app

COPY target/docker/app.jar /app/app.jar

COPY target/docker/LICENSE /licenses/LICENSE
COPY target/docker/camellia-MIT /licenses/camellia-MIT

RUN groupadd --gid 1000 kailash \
    && useradd --uid 1000 --gid kailash --create-home --shell /usr/sbin/nologin kailash \
    && mkdir -p /data/kailash-camellia/routes \
    && chown -R kailash:kailash /data
USER kailash

EXPOSE 16379 18081

ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "/app/app.jar"]
