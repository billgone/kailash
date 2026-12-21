---
tags: [guide]
---

# pytest fixture

把申请和释放写进 pytest fixture，测试函数就只需要接收准备好的 slot。
Python client 不附带 pytest 插件，下面用 `KailashClient` 写两个例子：每个测试一个
slot，以及整个会话共享 slot、每个测试前恢复快照。client 安装见 [Python](../clients/python.zh.md)。

## 函数级 slot fixture { #a-function-scoped-slot-fixture }

下面每个测试申请一个 slot，并在 teardown 中释放底层资源。断言失败时，`finally`
也会尝试清理：

```python
import pytest
from kailash_client import AcquireRequest, Credentials, KailashClient, Slot, SlotSpec
from kailash_client.generated.models import PgSeedSpec, PgSlotSpec

@pytest.fixture(scope="session")
def kailash_client() -> KailashClient:
    return KailashClient.builder(
        "http://<your-host>:48080",
        Credentials.password("<user>", "<password>"),
    ).build()

@pytest.fixture
def pg_slot(kailash_client: KailashClient) -> Slot:
    slot: Slot = kailash_client.slots.acquire(
        AcquireRequest(
            spec=SlotSpec(
                PgSlotSpec(
                    schema_suffix="it",
                    caller_app="my-suite",
                    caller_run="local",
                    timeout_seconds=900,
                    seed=PgSeedSpec(
                        seed_sql=[
                            "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
                            "INSERT INTO t VALUES (1, 'alpha')",
                        ]
                    ),
                )
            )
        )
    )
    try:
        yield slot
    finally:
        kailash_client.slots.release(slot.slot_id)
```

测试直接要它就行：

```python
def test_lists_seeded_rows(pg_slot: Slot) -> None:
    assert pg_slot.resource_name.startswith("kg_")
    # 用 pg_slot.urls / pg_slot.credentials 连上去，随意断言
```

连接不用多做任何事：按你的驱动选 `urls` 里的键，连同 `pg_slot.credentials` 原样交过去——SQLAlchemy 用 `pg_slot.urls["sqlalchemyPsycopg2"]`，psycopg/psql 用 `pg_slot.urls["libpqAuth"]`——每条 URL 都已注入 `search_path`，不带前缀的 SQL 直接落在 slot 的 schema 里。只有用 `pg_slot.connection` 的字段（host/port/db）自己拼连接时，才需要自己设 `search_path`。

接到自己的套件里时，留意这三点：

- seed 随 acquire 的 spec 一起走，fixture一次调用直接落在 `PROVISIONED`——没有
  单独的 provision 步骤；
- `timeout_seconds` 必填（服务端上限 `kailash.slot.max-timeout`，默认 1h）。示例使用
  900 秒，实际应按测试或共享 fixture 的预期使用时长设置；
- release 放在 `yield` 后的 `finally` 中，断言失败时仍会尝试释放 slot。

## 会话级共享 slot { #a-session-scoped-shared-slot }

每个测试一个 slot 是最干净的默认值，但逐测试 acquire 每次要花几秒。跨整个会话共享
一个 slot 也可以，但需要在测试之间恢复基线：acquire 时加载一次 seed，
随后创建快照，每个测试开始前 restore。

```python
import pytest
from kailash_client import AcquireRequest, KailashClient, Slot, SlotSpec
from kailash_client.generated.models import PgSeedSpec, PgSlotSpec

@pytest.fixture(scope="session")
def shared_pg(kailash_client: KailashClient) -> dict:
    slot: Slot = kailash_client.slots.acquire(
        AcquireRequest(
            spec=SlotSpec(
                PgSlotSpec(
                    schema_suffix="shared",
                    caller_app="my-suite",
                    caller_run="local",
                    timeout_seconds=3600,  # must outlive the whole run
                    seed=PgSeedSpec(seed_sql=["CREATE TABLE t (id INT PRIMARY KEY)"]),
                )
            )
        )
    )
    snapshot = kailash_client.slots.snapshot(slot.slot_id)
    try:
        yield {"slot": slot, "snapshot_id": snapshot.snapshot_id}
    finally:
        kailash_client.slots.release(slot.slot_id)

@pytest.fixture
def pg(kailash_client: KailashClient, shared_pg: dict) -> Slot:
    kailash_client.snapshots.restore(shared_pg["snapshot_id"])
    return shared_pg["slot"]
```

共享 slot 能减少重复申请，但测试之间就需要配合：

- **按整个会话设置 TTL。** slot 过期后会被 sweeper 回收，后面的测试就无法继续使用它。
  示例取 3600 秒，也就是服务端默认上限；实际按会话的预期时长配置。
- **并行 worker 不能共享一个 slot。** 用 `pytest -n`（xdist）时，给每个 worker
  分别 acquire 一个 slot，driver 会生成随机资源名；共享 slot 的套件则应串行执行。
- **断言失败时，fixture 的 `finally` 仍会尝试 release。** 如果进程被强制终止，
  teardown 可能无法执行；未释放的 slot 会在到期后由 sweeper 回收。
- 这里的快照是回滚点，不是存档——如果你想让每次*运行*都整个跳过 seed 初始化，改成从
  预置快照 acquire，见 [Seed 与快照](seeds-and-snapshots.zh.md)。

## 接下来 { #whats-next }

同一套生命周期的 JUnit 5 版本见 [JUnit 集成测试](junit-it.zh.md)；多个 slot 共用
一套登录的写法见 [凭证组](credential-groups.zh.md)。
