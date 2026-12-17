#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

FROM bellsoft/liberica-openjdk-debian:25

ENV JAVA_TOOL_OPTIONS=-XX:-UseBASE64Intrinsics

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 1000 kailash \
    && useradd --uid 1000 --gid kailash --create-home --shell /usr/sbin/nologin kailash

WORKDIR /app
COPY target/docker/app.jar /app/app.jar
COPY target/docker/LICENSE /licenses/LICENSE

USER kailash
EXPOSE 18081
ENV SERVER_PORT=18081

HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=6 \
  CMD curl -fsS http://localhost:18081/actuator/health || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
