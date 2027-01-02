---
tags: [administration]
---

# 指标与监控

kailash 暴露的全部指标都从一个地方出：engine 的 `/actuator/prometheus`。该端点仅
ROOT 可用——匿名请求 401，USER 与 AGENT 403——所以 Prometheus 抓取配置必须在
`Authorization: Bearer <token>` 头里带 ROOT token（角色与归属规则见
[认证与归属](../concepts/auth-ownership.zh.md)）。token 由 `POST /api/auth/login`
换取，缺省签发后 12 小时过期（`KAILASH_AUTH_TOKEN_TTL` 可改：裸数字按小时，也可带
`s` / `m` / `h` 后缀）。写死在抓取配置里的 token 过期后失效，之后每次抓取都返回 401，
直到换上新 token；HTTP Basic 缺省关闭，不能用来绕过这一点。engine 自身序列带公共标签
`kailash_source=engine`；远端 agent 内记录的指标由 engine 经 agent 的 WebSocket
连接主动拉取、校验后合并进同一端点，每个数据点打 `kailash_source=<agentId>`。
**agent 自身不开任何指标端口**——`/actuator/prometheus` 与 `/actuator/metrics`
在 agent 上是 404——所以 Prometheus 只需要抓 engine 一个地址。标签值由 engine
从连接身份上取（快照里自带的 `kailash_source` 标签一律丢弃），一个 agent 无法把
自己的数据伪装成另一个 agent 的。

## 抓取时发生什么 { #what-happens-at-scrape-time }

同名同类型的族合并到一行 `# TYPE` 下。转发的族与 engine 自身序列（或另一个
agent 的族）同名但类型不同时被扣下——计入
`kailash_agent_metrics_withheld_families`，不出现在输出里。任何转发故障都不会
把端点打挂：合并过程中出任何异常，端点都退回只写 engine 自身结果，同时
`kailash_agent_metrics_forwarding_errors_total` 加一。

## agent 指标怎么被拉取 { #how-agent-metrics-get-pulled }

每个在线远端 agent 的拉取时机：定时调度（间隔
`kailash.agent-metrics.pull-interval`，缺省 10s）、agent 注册或重连成功后立即
一次、以及下面的手动刷新接口。同一 agent 同时最多一个拉取在跑；上一轮还没
结束的 agent 会被调度轮跳过。

其余 `kailash.agent-metrics.*` 配置（值不合法时应用拒绝启动）：

| 键 | 缺省 | 含义 |
| --- | --- | --- |
| `pull-timeout` | 5s | 单次拉取的超时 |
| `stale-after` | 30s | 这么久没有拉取成功，该 agent 的转发族就暂停暴露 |
| `failure-log-interval` | 5m | 同一 agent 同一原因的失败日志最小间隔 |
| `max-snapshot-bytes` | 4MiB | 单份快照的大小上限，按重新编码成 JSON 后的字节数计 |
| `max-snapshot-families` | 2000 | 单份快照的族数上限 |
| `max-snapshot-points` | 50000 | 单份快照的数据点上限 |

## 状态指标 { #status-metrics }

这些是 engine 自己的 Micrometer 指标，每个 agent 一组：agent 状态记录建立时
创建，agent 账号删除时移除。`kailash_source` 取 agentId。

| Prometheus 名 | 标签 | 含义 |
| --- | --- | --- |
| `kailash_agent_metrics_up` | `kailash_source` | 最近一次拉取成功且 agent 在线为 1，否则 0 |
| `kailash_agent_metrics_pull_failures_total` | `kailash_source`、`reason` | 拉取失败累计次数（`reason` 如 `timeout`、`disconnected`、`agent_error`、`invalid_snapshot`） |
| `kailash_agent_metrics_pull_seconds` | `kailash_source`、`trigger` | 拉取耗时（`trigger` = `scheduled` / `register` / `manual`） |
| `kailash_agent_metrics_withheld_families` | `kailash_source` | 当前因类型冲突被扣下的转发族数 |
| `kailash_agent_metrics_forwarding_errors_total` | 无 | 转发数据导致抓取端点退回只输出 engine 自身结果的次数 |

## 手动刷新：POST /api/agent-metrics/refresh { #manual-refresh-post-apiagent-metricsrefresh }

仅 ROOT。不带参数刷新全部在线远端 agent；`?agentId=<id>` 收窄到单个（参数出现
但为空白是 400）。调用同步执行——各 agent 并行拉取、全部结束后返回，最坏情况
约两个 `pull-timeout`。请求合法一律 200；部分 agent 失败不改状态码，逐条
写在结果里：

```bash
curl -sS -X POST 'http://<your-host>:48080/api/agent-metrics/refresh' \
  -H 'Authorization: Bearer <ROOT-token>'
```

```json
{
  "succeeded": 1,
  "failed": 1,
  "skipped": 0,
  "results": [
    { "agentId": "agent-a", "outcome": "success", "elapsedMs": 12,   "familyCount": 67,   "reason": null },
    { "agentId": "agent-c", "outcome": "failed",  "elapsedMs": 5000, "familyCount": null, "reason": "timeout" }
  ]
}
```

`outcome` 取 `success`、`failed` 或 `skipped`；`reason` 只在结果不是 `success`
时有值（比如 `not_connected`——指定的 agent 当前不在线；`embedded_agent`——地址
写的是内嵌 agent。内嵌部署里 driver 跑在 engine 进程内，它们的指标本来就是
engine 自身序列、来源标签 `engine`）。

agent 断连时，它的快照立即被丢弃、转发族停发（`up=0`）；重连注册后拉取自动
恢复——不需要手动刷新。agent 重启后计数器从 0 重新开始，engine 原样转发、不做
调整：Prometheus 的 `rate()` 与 `increase()` 自己会吸收 counter 重置，agent 的
`process_start_time_seconds` 也在转发范围内，重启时刻可以直接看出。

## driver 指标命名约定 { #naming-conventions-for-driver-metrics }

driver 的计时器与计数器用 Micrometer 名 `kailash.<category>.driver`。Prometheus
输出里 `.` 与 `-` 变 `_`，计时器以 `_seconds` 结尾
（`kailash.redis-ns.driver` → `kailash_redis_ns_driver_seconds`）。标签只允许
`operation`、`phase`、`outcome`；时间单位统一是秒。直方图桶在两个 application
文件里配置成完全相同的值——agent 的和 engine 的 `application.yml`——因为内嵌部署
里同一份 driver 代码跑在两种进程里；桶不一致时，同一个族在一边是直方图、另一边
是摘要，engine 会扣下转发的那份。只配桶、不配 client 侧分位数（配桶的计时器
输出直方图而非摘要）；分位数在查询端用 `histogram_quantile()` 计算，可以跨
agent、跨时间窗口聚合。

## PostgreSQL 池指标 { #postgresql-pool-metrics }

PostgreSQL 空资源池的 engine 侧指标也从同一个 `/actuator/prometheus` 端点输出。
当前 `layer` 恒为 `empty`；已初始化池尚未实现。标签刻意不包含 schema 名、角色名、
密码、seed SQL 或完整 pool key。

| Prometheus 名 | 类型 | 标签 | 含义 |
| --- | --- | --- | --- |
| `kailash_pool_resources_total` | Gauge | `instance_name`、`state`、`layer` | 按状态统计的当前池资源数。每个已启用池的实例会预注册全部状态，因此没有 `READY` 序列时也会输出 `0`。`READY` 不占实例租约容量。 |
| `kailash_pool_wait_oldest_seconds` | Gauge | `instance_name`、`state`、`layer` | 在 `PREPARING`、`REVOKING`、`RECYCLING`、`DISCARDING` 中等待最久的资源年龄；已确认的 DISCARD 墓碑在下次复查被认领前不计入。 |
| `kailash_pool_release_to_ready_seconds` | Histogram | `instance_name`、`layer` | 从 release 同步撤权成功，到重建资源进入 `READY` 的时间。release 时间会持久化，engine 重启不会把正在进行的统计清零。 |
| `kailash_pool_recycle_duration_seconds` | Histogram | `instance_name`、`outcome`、`layer` | worker 回收耗时，按 `outcome` 分开。 |
| `kailash_pool_acquire_total` | Counter | `result`、`category` | 池化 acquire 结果：`hit`、`miss`、`wait`、`no_capacity`；`category` 为 `postgresql`。 |
| `kailash_agent_operation_seconds` | Histogram | 原有 `op`/`phase`/`outcome` 标签，加 `poolAction` | agent journal/RPC 耗时。池化 deprovision 用 `poolAction` 区分 `REVOKE`、`RECYCLE`、`DISCARD`；非池化操作使用 `poolAction="none"`。按直方图惯例查询 `_bucket`、`_sum`、`_count`。 |

最老等待超过 `kailash.pool.oldest-wait-warn`（缺省 60 秒）时 engine 会打 WARN。
下面的 Prometheus 规则表达式可作为起点；阈值要按你的 acquire 延迟要求和 worker
处理能力调整。

```yaml
groups:
  - name: kailash-postgresql-pool
    rules:
      - alert: KailashPgPoolOldestWait
        expr: max by (instance_name, state, layer) (kailash_pool_wait_oldest_seconds) > 120
        for: 5m
        labels:
          severity: warning
        annotations:
          summary: "PostgreSQL pool work has been waiting for more than 120 seconds"

      - alert: KailashPgPoolNoReadyResources
        expr: kailash_pool_resources_total{state="READY"} == 0
        for: 10m
        labels:
          severity: warning
        annotations:
          summary: "PostgreSQL pool has no READY resources"

      - alert: KailashPgPoolRecycleFailures
        expr: sum by (instance_name) (rate(kailash_pool_recycle_duration_seconds_count{outcome="failure"}[10m])) > 0
        for: 5m
        labels:
          severity: critical
        annotations:
          summary: "PostgreSQL pool recycle is failing"

      - alert: KailashPgPoolReleaseToReadySlow
        expr: histogram_quantile(0.95, sum by (le, instance_name, layer) (rate(kailash_pool_release_to_ready_seconds_bucket[10m]))) > 60
        for: 10m
        labels:
          severity: warning
        annotations:
          summary: "PostgreSQL pool p95 release-to-ready exceeds 60 seconds"

      - alert: KailashPgPoolAcquireMissRatioHigh
        expr: sum(rate(kailash_pool_acquire_total{result="miss"}[10m])) / sum(rate(kailash_pool_acquire_total[10m])) > 0.5
        for: 10m
        labels:
          severity: warning
        annotations:
          summary: "More than half of PostgreSQL pool acquires missed READY resources"

      - alert: KailashPgPoolRecycleOperationFailures
        expr: sum by (poolAction) (rate(kailash_agent_operation_seconds_count{op="DEPROVISION",poolAction="RECYCLE",outcome=~"failure|timeout"}[10m])) > 0
        for: 5m
        labels:
          severity: critical
        annotations:
          summary: "PostgreSQL pool RECYCLE agent operations are failing or timing out"
```

只要出现一次容量不足就要告警时，可用
`increase(kailash_pool_acquire_total{result="no_capacity"}[10m]) > 0`。查看资源状态和
错误的列表/销毁端点见 [API 参考](../api-reference.zh.md#postgresql-empty-pool-administration)。

## 升级顺序 { #upgrade-order }

升级时先停旧 agent，再启动升级后的 engine：旧 agent 发的 `agent.register` notify 无法在新
控制面上完成注册。新 engine 启动后再启动新 agent。不能让新 agent 配旧 engine：
`agent.register` 是 agent 发给 engine 的 JSON-RPC request，旧 engine 不处理，新 agent 会一直
等到 register 超时；新 engine 还会以 `409 AGENT-1006` 拒绝版本比自己新的 agent。本协议在
内测阶段不保留旧 register notify 兼容。

## 接下来 { #whats-next }

包括刷新接口在内的端点清单见[API 参考](../api-reference.zh.md)。
