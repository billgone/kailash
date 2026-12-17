#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

FROM python:3.12-alpine
RUN apk add --no-cache postgresql-client redis curl bash \
    && pip install --no-cache-dir pymysql==1.1.* cryptography
RUN curl -fsSL -o /usr/local/bin/mc \
        https://github.com/minio/mc/releases/download/RELEASE.2025-02-15T10-36-16Z/mc.linux-amd64.RELEASE.2025-02-15T10-36-16Z \
    && echo "7a03ba39e158708a9e88f1bf5c346c6651b15c784e4b2c7150b5b5f282f43c28  /usr/local/bin/mc" \
        | sha256sum -c - \
    && chmod 0755 /usr/local/bin/mc

COPY init.py /init.py

COPY target/docker/LICENSE /licenses/LICENSE

USER nobody

ENTRYPOINT ["python3", "/init.py"]
