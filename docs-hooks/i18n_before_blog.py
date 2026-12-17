#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from collections.abc import Callable

from mkdocs.config.defaults import MkDocsConfig

def on_config(config: MkDocsConfig) -> MkDocsConfig:

    events: list[Callable[..., object]] = config.plugins.events["files"]
    for method in list(events):
        owner: object = getattr(method, "__self__", None)
        if owner is not None and type(owner).__module__.startswith("mkdocs_static_i18n"):
            events.remove(method)
            events.insert(0, method)
    return config
