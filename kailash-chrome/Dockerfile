#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

FROM debian:bookworm-slim@sha256:e67eeead736ff7bbe258ef088bff683635c561b1fcfefad0806c1df4ab49ce0e

RUN apt-get update && apt-get install -y --no-install-recommends \
    ca-certificates fonts-liberation libasound2 libatk-bridge2.0-0 libatk1.0-0 libc6 libcairo2 \
    libcups2 libdbus-1-3 libexpat1 libfontconfig1 libgbm1 libgcc-s1 libglib2.0-0 libgtk-3-0 \
    libnspr4 libnss3 libpango-1.0-0 libpangocairo-1.0-0 libstdc++6 libx11-6 libx11-xcb1 \
    libxcb1 libxcomposite1 libxcursor1 libxdamage1 libxext6 libxfixes3 libxi6 libxrandr2 \
    libxrender1 libxss1 libxtst6 nginx unzip \
    && rm -rf /var/lib/apt/lists/*
COPY chrome-linux64-149.0.7827.55.zip /tmp/
RUN unzip -q /tmp/chrome-linux64-149.0.7827.55.zip -d /opt/ && rm /tmp/chrome-linux64-149.0.7827.55.zip \
    && ln -s /opt/chrome-linux64/chrome /usr/bin/chrome
COPY nginx.conf /etc/nginx/nginx.conf
COPY entrypoint.sh /entrypoint.sh
COPY target/docker/LICENSE /licenses/LICENSE
RUN chmod +x /entrypoint.sh

RUN useradd --uid 10000 --user-group --shell /usr/sbin/nologin chrome \
    && mkdir -p /data \
    && chown -R chrome:chrome /data /var/lib/nginx /var/log/nginx
ENV HOME=/data
USER chrome

EXPOSE 9222
ENTRYPOINT ["/entrypoint.sh"]
