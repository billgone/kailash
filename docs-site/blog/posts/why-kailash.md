---
date: 2026-12-14
slug: why-kailash
tags: [design]
---

# In the AI era, testing becomes the bottleneck

## Agents code in parallel. Why do tests still queue?

In the AI era this is already our day-to-day: a group of coding agents working
on the same project at once, without stepping on each other's code (each in its
own git worktree, say, or its own git checkout). Say: one adding pagination to
the orders API, one chasing down an intermittent test failure, one swapping out
the admin dashboard's charts.

The code gets written fast now; the trouble is the tests. When they run, one
agent's cleanup deletes data another just created. Each suite passes on its own
but becomes unreliable when run alongside the others. More often than not
there's a single reason: the code isolation is fine, but they all point to the
same test database and the same index, and step on each other.

The responses usually take one of two forms. One patches the isolation gaps:
suffixes on database names, timestamps on indexes, rules about who may clean up
what. That holds for a handful of tasks; as more agents join in, the rules start
leaking — and when they leak, whether anything got hit, is down to luck. The
second avoids the shared environment altogether: unit tests run freely —
in-memory databases, mocks, nothing real touched — while integration and
end-to-end tests queue up to run serially, or get pushed to CI entirely. That's
the traditional route too. The local environment stays clean, but full
verification moves to the end of the pipeline: an agent finishes a change and
waits for the next CI run to learn whether it was right.

The two responses differ in form and point to the same fact: **test environments
don't go far enough, and testing becomes the bottleneck.** This wall existed
in the traditional era; the AI era has blown it up. Plenty of people are
already hitting it. [When Cursor launched its multi-agent
interface](https://cursor.com/blog/2-0), it wrote:

> "As we use agents more for coding, we've seen two new bottlenecks emerge:
> reviewing code and testing the changes."

## The wall: tests turn red — can they still be trusted?

[Currents](https://currents.dev/posts/what-breaks-when-your-test-suite-grows-from-20-to-500-tests),
which builds test infrastructure, aggregated numbers across teams they've
worked with: shared-database runs failed 15–30% of the time, versus under 2% with a
separate database per worker.

Worse, green isn't always real either. [Agentastic](https://www.agentastic.dev/blog/parallel-claude-code-worktree-problems),
which builds agent tooling, reviewed what still breaks in worktree workflows:
two agents can have perfect file isolation and still corrupt each other's test
assumptions through one Postgres, Redis, or object store — "a test passes because
another agent inserted the row." Which is worse still, isn't it?

And the most annoying part is that at first we don't know it's the tests: we
have to prove our own production code is fine first. Only after investigating
does it turn out another task ran cleanup, or a failed run left half its data
behind. In practice that means an agent burns a lot of time going back to
investigate — and there's no way to estimate in advance how much. Rerunning
becomes the first response. Red CI stops demanding attention. Tests that took
time to maintain become harder to trust.

[Toby Clemson's article on microservice testing](https://martinfowler.com/articles/microservice-testing/)
had already discussed the flakiness, runtime, and maintenance costs this
causes in end-to-end tests. AI coding makes these problems more frequent: it's
no longer just a few colleagues preparing and clearing data, but an
order-of-magnitude larger batch of agents working continuously. Putting "don't
touch my data" in a prompt doesn't make it a reliable isolation mechanism.

## Leave everything to CI, and feedback arrives late

As above, shared test data can't be trusted — so does leaving the full tests to
CI solve it? Unit tests and a few integration tests run locally, then the rest
waits until after the push. That has often been a reasonable compromise; with
agents developing in parallel, submissions explode, and so do the CI queue and
the rework.

[Anirudh Ramanathan's article](https://thenewstack.io/ci-for-coding-agents/)
calls the split between quick development checks and slower CI verification a
"two-loop tax." It describes agents making changes in seconds while remote
verification takes ten or fifteen minutes. The question it raises is practical:
can an agent verify its change and continue, or must it stop until another CI
run finishes?

The gap shows up in Anthropic's own numbers. [Rewriting its source control
system](https://www.anthropic.com/research/redesigning-source-control), the team
disclosed that in May 2026 it averaged around 2,500 changes merged per day; by
September, over 30,000. CI performs on the order of 25 million code checkouts per
day, "before counting developer environments, agent sandboxes, and research
jobs." The question they ask speaks to the same point as the two-loop tax. This
bottleneck existed in the traditional era too, and back then people could live
with it — but when hundreds or even thousands of changes can merge while tests
are running, what does CI even mean? Can anyone still live with it?

[Vercel CTO Malte Ubl](https://thenewstack.io/ai-agents-remote-sandboxes/) ran
out of patience with it:

> "You shouldn't have to commit and push just to test what an agent is working on."

This isn't an argument for removing CI. Running more integration and end-to-end
tests before submission means CI receives fewer failures that could have been
caught earlier—and fewer broken builds on main block subsequent merges.

But moving tests back onto the dev machine only eases it. Parallel development
raises CI's concurrency at the same time: multiple pipelines and shards need
databases and indexes simultaneously, and CI's contention for test resources
and its isolation demands are heavier than a dev machine's — with only a few
instances available, the queue only gets longer. Moving verification back onto
the dev machine, and giving every CI task its own isolated resources: drop
either end and the bottleneck reappears at the other. Both ends have to be
covered; both have to be solved.

## The agent needs to run the test, not just write it

In [Augmented Coding: Beyond the Vibes](https://newsletter.kentbeck.com/p/augmented-coding-beyond-the-vibes),
Kent Beck stresses that using AI does not remove the need to care about complexity,
tests, and coverage. He watches for agents manufacturing a pass by disabling or
deleting tests. [Claude Code's official guidance](https://code.claude.com/docs/en/best-practices)
puts the same requirement in one line: "Give Claude something it can run that
comes back pass or fail. Once it has that, it can keep going on its own and
you don't have to watch."

For backend changes, "can run" means a real database. There is no shortage of
firsthand material on this.

### serce: the environment must be recreatable from scratch

A software engineer at Canva, [serce](https://serce.me/), wrote a
[retrospective](https://serce.me/posts/2026-02-05-we-are-qa-engineers-now) that is
blunt about agents and test environments:

> "The agents can and will make mistakes, remove tables, drop whole databases,
> leave lots of mess behind. They will leave the environment in a broken state
> and then keep building on top of it. Given these constraints, the environment
> must be recreatable from scratch."

The standard he sets for the agent is equally unambiguous: "An agent should be
able to spin up the environment, run the scenario, assert, and tear it down at
the end." — spin it up, run it, assert, tear it down, without pulling a person
back into the loop.

### Encore: a shared staging instance breaks the loop

[Encore's analysis](https://encore.dev/articles/best-database-setup-for-ai-coding-agents)
explains the loop behind this: a coding agent changes a database the way it
changes code — write a migration, run the tests, read the errors, try again,
several times in one session:

> "That loop only works when the database is something the agent can create,
> migrate, break and recreate without asking anyone, and it breaks down when
> the only Postgres around is a shared staging instance, because a half-applied
> migration from one session becomes the starting state of the next one, and
> a test that passed against yesterday's rows fails against today's."

### Databricks acquires Neon: 80% of databases created by agents

Real money has already been placed on this direction.
[Databricks' press release](https://www.databricks.com/company/newsroom/press-releases/databricks-agrees-acquire-neon-help-developers-deliver-ai-systems)
acquiring Neon, dated May 2025, disclosed:

> "Recent internal telemetry showed that over 80 percent of the databases
> provisioned on Neon were created automatically by AI agents rather than by
> humans, underscoring how explosively agentic workloads are growing."

The press release also names the crux: "Agents operate at machine speed and
traditional database provisioning often becomes a bottleneck." Neon's answer is
a fully isolated Postgres instance in 500 milliseconds or less.

Compiler verification runs and checks the output; Cognition's
[Devin Bots](https://devin.ai/blog/introducing-devin-bots) ran over two thousand
screenshot tests in delivering an Android app. From what's been made public,
neither involves a database that has to be prepared and isolated — which is how
16 Claude agents could ship a C compiler and Devin Bots could deliver an Android
app. But tests
for orders, payments, and content systems can't start without an isolated
database to talk to. Having tests in the repository isn't enough: if connection
details come from a person, a database requires an administrator to create it,
and failures need someone to clean up afterwards, the agent can only do part of
the job. More agents create more requests for the same people.

## The million-line demos don't have databases

From the vendor showcases, it can look like these problems were solved long ago.

[Cursor has shown](https://cursor.com/blog/scaling-agents) hundreds of workers
running concurrently, producing a browser written from scratch at about one
million lines, a Windows 7 emulator at 1.2 million, Excel at 1.6 million.
An [Anthropic researcher](https://www.anthropic.com/research/building-c-compiler)
ran 16 parallel Claude agents for two weeks and produced a 100,000-line C compiler
that builds a bootable Linux and compiles QEMU and SQLite.

The results are real. But what the headlines leave out is real too: this is
compute-heavy software, not state-heavy. A test runs and its output is checked —
no isolated database to provision first, no other task that deletes test data.

Most real systems are the opposite. Operating systems and compilers are the
minority; the overwhelming majority — orders, payments, content, configuration —
talk to a database, an index, a cache, a message queue. The part the demos skip
is what gets prepared, isolated, and cleaned up every day.

Read those articles and the pages are mostly architecture, coordination, and
line counts. Cursor's barely mentions testing; Anthropic's has a whole section
on writing tests, but it's about a compiler's test suites and build verification
— again nothing that needs a database to be prepared, isolated, and cleaned up.
That's understandable — a showcase picks the project that best shows off
parallelism. But one thing the demos are honest about: the concurrency itself.
Hundreds of agents writing code at once is real; switch to a stateful project —
orders, payments — and that's hundreds of test runs happening at once, each
needing its database, index, and cache. Concurrency explodes, and the contention
for test resources explodes with it. What the demos never show is that part:
the agents can write the code — who provisions their test environment?

## Where should the test middleware run?

The middleware has to run somewhere. On the dev machine there are only two ways
to put it. One shared set: easy, but back to the opening scene of tests deleting
and overwriting each other's data. One set per task: isolated, but every
database, cache, and search engine now starts as a full stack — slow to start,
with CPU, memory, and disk all paying for the whole thing, which eats up the
very efficiency gain AI coding brought.

So the instinct is to push it off the machine?

### Move to a remote sandbox, and the bill gets steeper

One way to do that: put the whole agent into a remote
sandbox. One developer running more than 50 agent sessions found their Mac had
become the bottleneck. In the [report](https://thenewstack.io/ai-agents-remote-sandboxes/)
quoted earlier, Ubl also discusses dozens of agents building at once, competing
for one machine, and moving builds and tests to remote sandboxes.

Machines can be added remotely, but every sandbox still has a budget. For example,
[E2B's default base template](https://docs.e2b.dev/template/base-image) starts with
2 vCPU and 512 MiB of RAM, adjustable when building the template. The agent
vendors' own clouds are just as tight: [Codex cloud tasks](https://learn.chatgpt.com/docs/environments/cloud-environments)
run on VMs with 2 vCPU, 8 GiB of RAM, and 8 GiB of disk on the Plus plan, or
4 vCPU and 16 GiB on Pro. Running PostgreSQL, Elasticsearch, and Redis alongside the application requires
more CPU and memory — and you tend to need far more sandboxes than traditional
dev machines, while a large spec is too expensive and a small one can't hold
the application plus a whole set of middleware. The bottleneck hasn't gone away.

Image caches and snapshots can save installation, download, and startup time.
They don't remove the memory used by running databases. Moving an agent remotely
and supplying its test dependencies remain separate decisions.

If a sandbox can obtain separate test resources on shared services, that
duplication never has to happen — the sandbox keeps only application and test
code, the middleware stays on a shared server, and the schema or index each test
needs is acquired on demand, connection details returned and ready to use. The
same applies to a Windows or macOS laptop.

The other way to do that: hand it to a cloud vendor — subscribe to managed
databases, AWS RDS and the like. But they weren't built for tests; they were
built for production — high availability, auto-scaling, backups — and tests
rarely use any of it, yet all of it is still on the invoice; at most companies,
getting one opened means an approval process, so having an agent open one on
demand is essentially out of the question.

These solutions — shared or per-task on the dev machine, moved into a sandbox,
handed to a cloud vendor — share one line of thinking: find the services a place
to run. Yet the sandbox section already pointed at another direction: the
middleware stays put on a shared server, and the schema or index each test needs
is acquired on demand. Don't move the services. Hand out the resources.

## Testcontainers: what it gets right, where it gets stuck

Handing out resources on demand: the most common answer today is Testcontainers,
and what it gets right comes first.

It writes the dependencies into the test code. Integration tests run against a
real PostgreSQL, a real Redis — no pretending H2 is PostgreSQL. Which service,
which version: declared in the repository, so any machine with Docker runs it
the same way, with no dependence on what someone once installed by hand on one
particular machine. Containers start and tear down with the tests, every run
from a clean state. Nobody waits for a database to be assigned; nobody has to
remember to clean up. Databases, caches, message queues, search engines — if
there is an image, it can be started. What used to run on conventions, waiting
in line, and someone watching over it becomes a few lines of code.

The direction is right, and it sounds ideal — but what holds it back is the
granularity of what gets handed out: a whole container set.

Why? Because true isolation means a full set per task. The data no longer
collides, but every run starts the containers again — the Currents article
reports database-container startup times of 30–60 seconds cold and 5–10 seconds
even with pre-warmed images — and CPU, memory, and disk pay for the whole stack.
A dozen stacks on one machine: don't expect them to run like one. To go faster,
a container gets shared across a test class, a worker, or an
[entire suite](https://java.testcontainers.org/test_framework_integration/manual_lifecycle_control/) —
but sharing only saves startups; the tables, indexes, and accounts inside it
aren't isolated by it. Isolate and it's slow; speed up and it's shared. The
tradeoff still lands on the tests — awkward.

A side note on memory: in most integration tests, the CPU goes to application
and test code, while the middleware holds memory that serves only a few test
paths, so its utilization stays low. One stack per task copies that
reserved-but-little-used memory for every task; pooling it is the
more efficient shape. And this round of memory pricing happens to be no
one-off:
[J.P. Morgan](https://www.jpmorgan.com/insights/global-research/artificial-intelligence/dram-memory-shortage-from-ai)
estimates DRAM prices will have risen more than 400% from the start of 2024 to
the end of 2026, and even the memory makers themselves see no end in sight —
Intel's CEO, [at the Cisco AI Summit](https://spectrum.ieee.org/dram-shortage):
"There's no relief until 2028"; [Micron's](https://www.tomshardware.com/pc-components/dram/micron-projects-tightening-ram-shortages-through-2028-as-it-generates-record-profit-record-86-25-percent-gross-margin-drives-over-usd53-billion-in-quarterly-profit):
"We do not have line of sight to when supply and demand will return to balance";
[SK Hynix's](https://finance.yahoo.com/technology/articles/sk-hynix-ceo-sees-even-185747698.html)
expects demand to stay above supply capacity "even beyond 2030."

Testcontainers offers another kind of reuse,
[Reusable Containers](https://java.testcontainers.org/features/reuse/), which
keeps containers across runs. But it's an experimental feature, its
documentation says it is not suited for CI, and some cleanup and networking
features are not fully supported — and it doesn't solve isolation either. CI
is exactly where concurrency matters most, and that door is closed there.

When one machine can't keep up, there is a cloud edition,
[Testcontainers Cloud](https://testcontainers.com/cloud/): containers start in
the cloud instead of on the local machine, with no changes to the tests. At
this point "don't move the services, hand out the resources" has taken shape in
embryo: no Docker to install on the dev machine; whoever runs a test gets a
container. It is a commercial SaaS, metered in cloud runtime minutes;
allowances and charges are on the
[official pricing page](https://testcontainers.com/cloud/pricing/).

Cloud changes where containers start and who supplies the compute. That solves
the resource-utilization problem, but the speed-versus-isolation tradeoff is
still unsolved and still sitting there: a set of tasks still needs as many
stacks as before, just started elsewhere.

So the whole Testcontainers lineup — local plus Cloud — gets stuck in the same
place: resources are handed out on demand, but what gets handed out is a whole
container set, not the small, isolated slice of data a test actually needs.

## Kailash: a different solution

The solutions so far all change where the services run; Kailash takes a
different one: leave the services where they are, and shrink the granularity of
what gets allocated down to the data itself.

### Don't move the services. Hand out the resources.

**Kailash is a source-available, self-hosted test resource manager.** It
manages the resources a shared service can hand out — PostgreSQL schemas,
Elasticsearch indexes, Redis databases, MinIO buckets, RabbitMQ vhosts, Chrome
browser contexts — as individually acquirable units. Test code or an agent
requests one; Kailash creates it and returns the connection details. The task
releases it when done; expiration covers what never reaches cleanup.

Against the full Testcontainers lineup (local + Cloud):

| | Testcontainers (local + Cloud) | Kailash |
|---|---|---|
| Allocation granularity | A full container set per task | One slice of data per task on a shared instance: a schema, an index, a database, a bucket |
| Service lifecycle | Containers start and stop with tests, and start again on every run | Services stay up; tasks create and release only their own slice of data |
| Isolation and speed | Isolate and it's slow; speed up and it's shared | Both: the data stays separate, the service never restarts |
| How cost grows | Scales linearly with task count; Cloud bills by cloud-runtime minutes | Scales with concurrently held slices, not with task count |
| Coverage | Anything with an image; ready-made modules for common services | The common test middleware behind one API; anything missing is a plugin you write |
| Deployment | Local Docker; in the cloud, an external SaaS | You deploy and host it yourself |

In our measurements, Kailash allocated a schema or an index in hundreds of
milliseconds — set that against the minutes it takes to start an Elasticsearch
instance from scratch: Kailash is far lighter.

The idea isn't Kailash's alone either. After wiring disposable database
environments for parallel agents, Microsoft's Cosmos DB team concluded that
"disposable environments turn that state into an explicit input for each task
rather than an accidental dependency on whatever another task last wrote."
The Currents article likewise recommends a separate database per worker — for
Postgres alone; Neon spins up Postgres databases in seconds. Kailash turns the
same idea into a general service with broader coverage, spread across the
PostgreSQL, Elasticsearch, Redis, and other middleware already in place.

### Test resources, acquired on demand

Looking back again, the bottleneck was the same one all along: the databases, indexes,
and other resources tests need are slow to prepare, hard to isolate, and
dependent on people to clean up. Share one set, and tests step on each other;
spin up a set per task, and it's heavy and slow; squeeze them into a sandbox,
and they don't fit; leave everything to CI, and feedback arrives late; leave it
to the agent to fetch, and it can't. Kailash turns these resources into an
on-demand layer — acquire on request, release when done, expiration as the
cleanup safety net — with one interface for dev machines, sandboxes, CI, and
agents. Here is what it provides.

**Supported services, and what one resource is**

| Service | One resource is | Also supports |
|---|---|---|
| PostgreSQL | A private schema with its own database role | Seeds, snapshots, credential groups |
| MySQL | A private database with its own user | Seeds, snapshots, credential groups |
| Elasticsearch | A private index | Index definitions, index templates, seeds, snapshots, credential groups |
| Redis | A private db or key; Kailash provides a dedicated Redis proxy for three isolation tiers, two of which go through it | Seeds, snapshots |
| MinIO | A private bucket | Object seeds, snapshots, credential groups |
| RabbitMQ | A private vhost | Topology declarations, snapshots, credential groups |
| Hatchet | A private tenant with its own token | Snapshots (rollback of the same tenant only; no template distribution) |
| Chrome | A private browser context, reached over CDP | A tunnel back to your machine |

**The life of one resource**

| Step | What happens |
|---|---|
| Acquire | Name the service and the test run. A seed or a snapshot can ride along, so the resource arrives ready to use |
| Placement | An instance is picked by health, version, and capacity; a version can be requested (MySQL 8.4, say) |
| Connect | Structured host, port, and database name, plus ready-made connection strings for common clients |
| Prepare data | Seed data at acquire; or seed data applied to an existing resource; or a snapshot, to acquire new resources from it later |
| Release | The resource and its dedicated account are deleted together |
| Forgot to release | Reclaimed at expiry; state survives an engine restart |

**Isolation and reuse**

| | How |
|---|---|
| Resource isolation | A random name and a dedicated account per resource; clients never get the instance's admin account |
| Access control | Permissions are separate: only your own resources and snapshots; anyone else's resource returns 403, and anyone else's snapshot returns 404 |
| Multi-tenancy | Placement by tenant; one tenant's resources never land on another tenant's instances |
| Shared login | When the app under test accepts one account, several resources can join one credential group (very useful for testing SaaS applications) |
| Data reuse | Two kinds of snapshot: a baseline deleted with its resource, and a template that can be handed out again and again |

**Ways in**

| Who | How |
|---|---|
| Test code | Six clients — Java, Python, TypeScript, JavaScript, Go, Rust — generated from OpenAPI |
| JUnit, pytest | Ready-made extensions and fixtures that handle acquire, prepare, and release |
| Other languages | Call the REST API directly |
| AI agents | An MCP server (16 resource-management tools) plus the official skill: acquire, inspect, and clean up on their own |

### Plugins: wire in what the official set doesn't cover

The official plugin catalog keeps growing, but however many there are, they
can't cover every piece of middleware. So every resource type in Kailash is a
plugin — the eight official ones included, all on the same plugin mechanism.
None of them is hard-wired into the core.

That allows two ways to plug in.

One is middleware everyone uses that the official set hasn't reached yet.
Whoever needs it first writes it, and can share it — which, in the AI era, is
no great feat.

The other is middleware proprietary to one company. An in-house config center,
an internal message bus, storage that only a legacy system uses — nobody
outside is going to write that for you, yet its tests need an isolated
environment just the same. Write a plugin that only your company uses, and
those resources can be acquired, released, and reclaimed at expiry like
PostgreSQL or Redis — no more preparing them by hand.

What writing one takes, and what it gets you:

| | |
|---|---|
| What you write | Two jars: an SDK jar describing the acquire parameters, and a driver jar that performs the concrete operations — creating, releasing, and so on — for this type of resource |
| What you don't touch | The engine core; acquire, placement, expiry reclamation, access control, and audit — those are the engine's job, already there |
| What comes along | The unified API, six language clients, MCP tools and the skill |
| What you still write | How to create a resource on this service, load a seed, take a snapshot of the data — the driver implements these operations, and declares the ones this service doesn't support |
| Where to start | The repository ships a minimal example plugin that needs no containers at all; start from it |

Back to that group of agents at the start: each task gets its own schema or
index and hands the connection details to its application. Data setup needs no
scheduling, cleanup can't delete another task's resources, and CI concurrency is
no longer capped by the number of database instances.

**AI raised the parallelism of writing code. Kailash takes care of the
parallelism of running tests.** Next: the
[Quickstart](../../getting-started/quickstart.md).
