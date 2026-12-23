# Booktest-Scala Usage Guide

This guide is for using booktest-scala as a testing framework in your Scala project.

## Installation

Add to your `build.sbt`:

```scala
libraryDependencies += "io.github.arauhala" %% "booktest-scala" % "0.4.1" % Test
```

Cross-compiled for Scala 2.12, 2.13, and 3.3.

## Writing Tests

### Basic Test

Create a test class extending `TestSuite`:

```scala
package myproject

import booktest.*

class MyTests extends TestSuite {
  def testExample(t: TestCaseRun): Unit = {
    t.h1("Example Test")
    t.tln("This line is checked against the snapshot")
    t.iln("This info line is NOT checked (useful for debugging)")
  }
}
```

### Test Output Methods

| Method | Description | Checked in Snapshot |
|--------|-------------|---------------------|
| `t.h1(text)` | Level 1 header | Yes |
| `t.h2(text)` | Level 2 header | Yes |
| `t.h3(text)` | Level 3 header | Yes |
| `t.tln(text)` | Test line with newline | Yes |
| `t.t(text)` | Test text (no newline) | Yes |
| `t.iln(text)` | Info line with newline | Info-only (cyan) |
| `t.i(text)` | Info text (no newline) | Info-only (cyan) |
| `t.key(key, value)` | Labeled key-value pair | Yes |
| `t.assertln(condition)` | Assert and output OK/FAILED | Yes |
| `t.assertln(label, cond)` | Assert with label | Yes |
| `t.warnOver(label, value, max, unit)` | Info line `label: value`; warns if over `max` | Info-only |
| `t.warnUnder(label, value, min, unit)` | Info line `label: value`; warns if under `min` | Info-only |
| `t.warnln(condition, message)` | Info line `ok` or `WARNING: message`; warns if false | Info-only |
| `t.warn(message)` | Warning only; writes nothing into the book | No |
| `t.fail(msg)` | Mark test as failed (no exception) | N/A |
| `t.f(text)` | Fail content — always marks test failed | Yes |
| `t.fln(text)` | Fail content with newline | Yes |
| `t.diff()` | Mark current line as a diff | N/A |
| `t.file(name)` | Get File in test assets dir | N/A |

Note: `t.tln` and `t.iln` can be called without parentheses to output an empty line.

#### How info content interacts with snapshots

`t.i` / `t.iln` content is written into the same `.md` snapshot file as
`t.t` / `t.tln` — there is no separate sidecar. The difference is in how
diffs are reported:

- A token mismatch produced by `t.t` / `tln` increments the test's diff
  counter, surfacing as a yellow `?` diff line and a DIFF result.
- A token mismatch produced by `t.i` / `iln` increments only the
  *info-diff* counter, surfacing as a cyan `.` line. It does NOT fail
  the test.

This is why `t.t("parsing..").iMsLn { ... }` is safe: the timing token
is info-typed, so a `0ms` snapshot can match a `7ms` actual run with
just an info-diff. Tokens are aligned 1:1 with the snapshot stream
regardless of type, so a length-changing info value does not cascade
into a diff on neighboring `t.t` content.

**Output that disappears is a DIFF.** If the snapshot has non-blank lines
that the output skipped, the case is DIFF and the report lists them with a
`-` marker. This covers lines at the end of the book and lines at the end of
a section, just before a heading: before 0.4.17, a check printed last in the
book or in a section could be deleted and the case still passed. Blank lines
never count. Two consequences to know:

- **Info lines count too.** Fewer `i`/`iln` lines than the snapshot has at
  the end of a section or of the book now gives DIFF (extra ones stay OK).
  Keep such counts fixed, or log them with `println` instead.
- **Empty output fails.** A test that prints nothing against a non-empty
  snapshot is DIFF.

Sections may come in another order than the snapshot's, within one limit: a
heading's seek wraps around to the start of the snapshot only while the cursor
is still inside it. Once the snapshot's LAST section has been printed, the
cursor is at the end and later headings are not found, so a book that prints
the snapshot's last section before others (reversing the sections, say) is
DIFF, as it always was. Otherwise, lines a heading skips are judged at the end
of the test, and count as missing only if no other part of the output printed
them. A section that is really gone is still DIFF when the others are
reordered.
Missing lines are listed at the end of the report, grouped by the heading
they were skipped before.

Not covered yet:
- a tested line replaced by an info line still passes;
- `anchor`, `seekPrefix` and `jump` still skip snapshot lines silently;
- extra output lines shift what the following lines are compared against, so
  extra info lines can make a line dropped later, even in another section,
  count as printed (the line-by-line comparison does not realign).

If you do not want timings (or any volatile value) baked into the
snapshot at all, write them with `println` to the test log instead, or
use `t.iMsLn`'s sibling helpers and accept the cyan info-diffs as
intended.

### Metrics with Tolerance

For data science workflows where numeric values vary slightly between runs:

```scala
class MetricsTests extends TestSuite {
  def testModelMetrics(t: TestCaseRun): Unit = {
    t.h1("Model Evaluation")

    // Absolute tolerance - value kept stable if within tolerance
    t.tmetric("accuracy", 0.923, tolerance = 0.01)
    t.tmetric("f1_score", 0.891, tolerance = 0.02)

    // Percentage-based tolerance
    t.tmetricPct("auc_roc", 0.945, tolerancePct = 2.0)

    // Direction constraints - prevent regressions
    t.tmetric("accuracy", 0.923, tolerance = 0.01, direction = Some("min"))   // must not decrease
    t.tmetric("error_rate", 0.077, tolerance = 0.01, direction = Some("max")) // must not increase

    // Info-only metrics (not snapshot-checked)
    t.imetric("training_time_s", 142.5)

    // Key-value output
    t.key("model", "random_forest")
    t.key("features", "128")

    // Numeric values with units
    t.tLongLn(50000L, "items")
    t.tDoubleLn(3.14, "seconds", max = 5.0)
  }
}
```

### Tables

```scala
class TableTests extends TestSuite {
  def testTables(t: TestCaseRun): Unit = {
    // Table from headers and rows
    t.ttable(Seq("Model", "Accuracy", "F1"), Seq(
      Seq("RF", "0.92", "0.89"),
      Seq("XGB", "0.94", "0.91")
    ))

    // Table from Map (info-only)
    t.itable(Map("learning_rate" -> "0.01", "epochs" -> "100"))

    // Table from case classes
    case class Result(model: String, accuracy: Double)
    t.ttable(Seq(Result("RF", 0.92), Result("XGB", 0.94)))
  }
}
```

### Images

```scala
class ImageTests extends TestSuite {
  def testPlot(t: TestCaseRun): Unit = {
    // Create an image file in the test directory
    val plotFile = t.file("confusion_matrix.png")
    generatePlot(plotFile)

    // Include in tested snapshot output
    t.timage(plotFile, "Confusion Matrix")

    // Include as info-only (not snapshot-checked)
    t.iimage(plotFile, "Debug visualization")

    // Rename file to content hash for deterministic references
    t.renameFileToHash("confusion_matrix.png")
  }
}
```

### Snapshot Caching

Cache expensive computations that don't need to re-run every time:

```scala
class ExpensiveTests extends TestSuite {
  def testModelTraining(t: TestCaseRun): Unit = {
    // Only runs computation on first execution or when -S flag is used
    val model = t.snapshot("trained_model") {
      trainExpensiveModel()
    }

    // Cache with arguments - changing args invalidates the cache
    val predictions = t.snapshot("predictions", "test_dataset_v2") {
      model.predict(loadTestData())
    }

    t.tmetric("accuracy", evaluate(predictions), tolerance = 0.01)
  }
}
```

Use `-S` (recapture) to force recomputation of all cached snapshots.

### Temporary Directories

Scratch files that persist between dependent tests but are cleared on re-run.
They live in `books/.out/<suite>/<test>.tmp/` and are **never** committed to
Git — use `t.file(name)` instead for files that should reach the snapshot
(images, graphs embedded in the report markdown).

```scala
class DataPipelineTests extends TestSuite {
  val prepare = test("prepare") { (t: TestCaseRun) =>
    val dataDir = t.tmpDir("data")
    val outputFile = t.tmpFile("data/processed.csv")
    // Write data to outputFile...
    t.tln(s"Wrote data to ${outputFile.getName}")
    outputFile.getAbsolutePath
  }

  test("analyze", prepare) { (t: TestCaseRun, dataPath: String) =>
    // Access files created by the dependent test
    t.tln(s"Reading from: $dataPath")
  }
}
```

### Async Support

```scala
import scala.concurrent.Future

class AsyncTests extends TestSuite {
  def testFutures(t: TestCaseRun): Unit = {
    // Await a future
    val result = t.await(Future {
      expensiveComputation()
    }(t.ec))

    // Run an async block with implicit ExecutionContext
    val data = t.async { implicit ec =>
      val f1 = Future(fetchData("source1"))
      val f2 = Future(fetchData("source2"))
      t.await(Future.sequence(Seq(f1, f2)))
    }

    t.tln(s"Got ${data.size} results")
  }
}
```

### Performance Testing

```scala
class PerfTests extends TestSuite {
  def testPerformance(t: TestCaseRun): Unit = {
    t.h1("Performance Benchmarks")

    // Measure raw time
    val (ms, result) = t.ms {
      heavyComputation()
    }
    t.tln(s"Completed in ${ms}ms")

    // Execute block and print elapsed time as info
    t.iMsLn("Database query") {
      db.query("SELECT * FROM users")
    }

    // Measure us/operation
    t.iUsPerOpLn(10000, "List append") {
      List(1, 2, 3) :+ 4
    }
    t.tUsPerOpLn(10000, "Vector append") {
      Vector(1, 2, 3) :+ 4
    }
  }
}
```

### Warnings (performance regressions)

Timing under `-pN`, GC pauses and other load is too noisy to fail a test on,
but a large drop should still be seen. A **warning** flags a result without
failing the case:

```scala
def testIndexing(t: TestCaseRun): Unit = {
  val (ms, rows) = t.ms(buildIndex())
  t.warnUnder("throughput", rows / ms.toDouble, 10.0, "k/s")  // higher is better
  t.warnOver("p95", p95Ms, 250, "ms")                         // lower is better
  t.warnln(hitRate > 0.9, "cache hit rate dropped")
  if (gcPauses > 3) t.warn(s"$gcPauses GC pauses during the run")
}
```

- A warning never changes the verdict: the case stays OK, the run stays green.
- The book stays stable. `warnOver`/`warnUnder` always write one info line
  (`p95: 812 ms`, plus ` (WARNING: over 250 ms)` when crossed), `warnln` always
  writes one (`ok` or `WARNING: ...`), and `warn` writes none. A line that only
  appears when something is slow would itself be a DIFF. Newlines in a label,
  unit or message become spaces for the same reason.
- A value that is not a number (say, a 0/0 throughput) always warns.
- The unit gets a separating space (`"ms"` prints `812 ms`), unless it is
  empty, starts with a space or is `%`.
- The console shows a count after the verdict (`ok 120 ms, 2 warnings`) and
  lists every warning after the summary.
- Every run rewrites `books/.out/warnings.md` and `books/.out/warnings.json`
  (empty when there were none): each warning with its case path, message,
  `kind` (`over`, `under`, `check` or `note`), label, value, threshold and unit,
  plus the run's time, thread count and JVM, and a format `version`. NaN and
  infinite values are written as strings. They
  are meant for a person or an agent to read after the run. A warning that does
  not reproduce when its case is re-run alone (`-p1`) was likely noise.
- `TestResult.warnings` and `RunResult.warnings` expose them to code.
- A case skipped by the result cache (`-C`) or by `-c` does not run, so it
  cannot re-raise its warnings. The report carries its warnings from the
  previous report forward with `"stale": true` ("not re-checked") rather than
  dropping them. A warning does not stop a case from being cached.
- Only a full run (`runMultipleSuites`, which the CLI uses) writes the report
  files; `runSuite` returns the warnings in its results only.

### Tests with Dependencies

Use the method reference API for type-safe dependencies:

```scala
class DataTests extends TestSuite {
  // First test returns data that gets cached
  val setup = test("setup") { (t: TestCaseRun) =>
    t.h1("Setup")
    val data = loadTestData()
    t.tln(s"Loaded ${data.size} records")
    data  // Return value is cached
  }

  // Dependent test receives the cached data
  test("process", setup) { (t: TestCaseRun, data: List[Record]) =>
    t.h1("Process")
    val result = process(data)
    t.tln(s"Processed: $result")
  }
}
```

#### Dependency caching (build-system semantics)

The producer's return value is persisted to `<output-dir>/.out/<suite>/<test>.bin`
on every successful (OK or DIFF) run. When you later run only a subset of
tests with `-t`, booktest behaves like a build system:

- A transitive dep is re-run **only if** it matches the filter, its `.bin`
  is missing, or `-r` / `--refresh-deps` is set.
- Otherwise the cached value is loaded from `.bin` at runtime, and the
  upstream test is not executed.

This matches Python booktest's behavior. To force every dep on the path
to re-run (e.g., before a benchmark where stale cached state would
mislead), pass `-r`:

```bash
sbt "Test/runMain booktest.BooktestMain -t process myproject.DataTests"      # process only; setup loads from .bin
sbt "Test/runMain booktest.BooktestMain -r -t process myproject.DataTests"   # setup re-runs too
```

### Setup and Teardown

```scala
class DatabaseTests extends TestSuite {
  private var db: Database = _

  // Prevent parallel execution when sharing mutable state
  override protected def resourceLocks: List[String] = List("database")

  override def beforeAll(): Unit = { db = Database.connect() }
  override def afterAll(): Unit = { db.close() }
  override def setup(t: TestCaseRun): Unit = { db.beginTransaction() }
  override def teardown(t: TestCaseRun): Unit = { db.rollback() }

  def testQuery(t: TestCaseRun): Unit = {
    val rows = db.query("SELECT count(*) FROM users")
    t.tln(s"Users: $rows")
  }
}
```

### Test Markers

Tag tests for selective execution:

```scala
class MixedTests extends TestSuite {
  mark("trainModel", TestMarkers.Slow, TestMarkers.GPU)
  mark("unitCheck", TestMarkers.Fast, TestMarkers.Unit)

  def testTrainModel(t: TestCaseRun): Unit = { /* ... */ }
  def testUnitCheck(t: TestCaseRun): Unit = { /* ... */ }
}
```

Predefined markers: `Slow`, `Fast`, `Integration`, `Unit`, `GPU`, `Network`, `Flaky`.

### Test Discovery

Test methods are discovered by reflection: any method starting with `test` whose first
parameter is `TestCaseRun`. Methods with additional parameters are only discovered if
they have a `@DependsOn` annotation — this prevents helper methods like
`testAllColumns(t: TestCaseRun, columns: List[String])` from being picked up as tests.

### HTTP Snapshotting

Capture HTTP responses for reproducible tests:

```scala
class ApiTests extends TestSuite {
  def testApi(t: TestCaseRun): Unit = {
    val client = HttpSnapshotting.createClient(t)
    val response = client.get("https://api.example.com/data")
    t.tln(s"Status: ${response.code}")
    t.tln(s"Body: ${response.body}")
  }
}
```

### Environment Variable Snapshotting

Mock environment variables in tests:

```scala
class ConfigTests extends TestSuite {
  def testConfig(t: TestCaseRun): Unit = {
    EnvSnapshotting.withEnv(Map("API_KEY" -> "test_key"), t) {
      val config = loadConfig()
      t.tln(s"API Key: ${config.apiKey}")
    }
  }
}
```

### Function Snapshotting

Cache expensive function calls:

```scala
class ExpensiveTests extends TestSuite {
  def testExpensive(t: TestCaseRun): Unit = {
    val cached = FunctionSnapshotting.cached[String, Result]("fetchData", t) { url =>
      // Only runs on first test execution, cached thereafter
      fetchFromNetwork(url)
    }
    val result = cached("https://example.com/data")
    t.tln(s"Result: $result")
  }
}
```

### Review Workflow (AI-Assisted Evaluation)

A structured way to collect items that need human (or AI) judgment, batch
them at the end of a test, and decide pass/fail. Mirrors Python booktest's
`start_review()` / `reviewln()` / `end_review()` flow.

```scala
class ModelReviewTests extends TestSuite {
  def testGptOutput(t: TestCaseRun): Unit = {
    val response = generateResponse("What is the capital of France?")

    t.h1("GPT Response")
    t.iln(response)

    t.startReview()
    // (label, value, passed)
    //   passed = Some(true)  -> [OK]
    //   passed = Some(false) -> [FAIL] (and instance is invalidated for retests)
    //   passed = None        -> [REVIEW] (needs human/AI decision)
    t.reviewln("Response is accurate", "Yes", Some(true))
    t.reviewln("Response is concise", s"${response.length} chars", None)
    // shorthand: condition -> [OK]/[FAIL]
    t.reviewln("contains 'Paris'", response.contains("Paris"))

    val allPassed = t.endReview()
    if (!allPassed) t.iln(s"${t.getReviewItems.size} item(s) need attention")
  }
}
```

`startReview()` writes a `## Review Section` header. Each `reviewln`
writes `[OK]`, `[FAIL]`, or `[REVIEW]` followed by the label and value.
`endReview()` returns true when nothing needs review.

### Snapshot Navigation (Advanced)

Booktest's snapshot reader maintains a CURSOR over the expected output.
By default each `t.tln` advances it linearly. For tests where order isn't
fixed (e.g., dictionary iteration), seek the cursor before writing:

```scala
def testNonLinearOutput(t: TestCaseRun): Unit = {
  // Headers automatically seek to a matching line in the snapshot, wrapping
  // around to its start, so sections may come in another order, as long as the
  // snapshot's last section is not printed before others. Since 0.4.17, non-blank
  // snapshot lines that no part of the output printed are a DIFF at the end.
  // Use anchor/seek explicitly when content arrives in non-fixed order.

  t.anchor("Total: ")           // seek to a line starting with "Total: ", then write the prefix
  t.tln(s"$total")              // continues writing on that anchored line

  t.anchorln("# Summary")       // seek to exact line, write it as tested

  // Manual cursor control:
  t.seekLine("Section A")       // exact match
  t.seekPrefix("Item ")         // line-prefix match
  t.seek(_.contains("FOOBAR"))  // arbitrary predicate
  t.jump(42)                    // absolute line number
}
```

For metric-style tolerance against the previous snapshot value, peek the
next expected token without consuming it:

```scala
def testTolerantOutput(t: TestCaseRun): Unit = {
  t.t("score: ")
  val previous = t.peekDouble.getOrElse(0.0)  // previous value from snapshot
  val current  = computeScore()
  // emit previous if within 5%, else current — keeps snapshot stable
  val toEmit = if (math.abs(current - previous) / previous < 0.05) previous else current
  t.tln(toEmit.toString)
}

// Peek API:
//   t.peekDouble: Option[Double]
//   t.peekLong:   Option[Long]
//   t.peekToken:  Option[String]
//   t.skipToken(): Unit
```

`tmetric`, `tLongLn`, `tDoubleLn` use this internally — most tests don't
need to touch peek directly.

### Live Resources

Share an expensive `AutoCloseable` (database, HTTP server, process) across
many test consumers. The runner builds it on first use and closes it
when the last consumer finishes. Pool/capacity allocations are held for
the resource's lifetime.

```scala
class StringServer(port: Int, payload: String) extends AutoCloseable {
  // ... starts/stops an HttpServer on `port` ...
}

class ServerTests extends TestSuite {
  // Plain test producing serializable state — same as today.
  val state: TestRef[String] = test("createState") { (t: TestCaseRun) =>
    t.tln("State: hello world"); "hello world"
  }

  // Live resource: depends on `state` (a TestRef) and a port from the
  // existing PortPool. Built once on first consumer; closed when the
  // last consumer finishes; port returned to the pool inside close().
  val server: ResourceRef[StringServer] =
    liveResource("server", state, resources.ports) {
      (s: String, port: Int) => new StringServer(port, s)
    }

  // Consumers depend on the ResourceRef and receive the live object.
  test("clientGet", server) { (t: TestCaseRun, http: StringServer) =>
    t.tln(s"GET /echo -> ${http.get("/echo")}")
  }

  test("clientLength", server) { (t: TestCaseRun, http: StringServer) =>
    t.tln(s"length: ${http.get("/echo").length}")
  }
}
```

#### Lifecycle: who builds, who closes

A live resource's lifecycle is **fully managed by the runner**. The
runner is the only thing that calls `build` and the only thing that
calls `close()`. Consumers only borrow the live instance for the
duration of one test.

The full lifecycle of one resource in a single run:

1. **Pre-pass — refcount reservation.** Before any test executes, the
   runner walks the set of selected tests and increments a refcount on
   every live resource each one transitively depends on. This is what
   keeps an instance alive across tests that share it: the refcount
   doesn't drop to zero until the last consumer has released.
2. **First acquire — build.** When the first consumer starts, the
   runner resolves the resource's deps (loading `TestRef`s from
   `.bin`, recursing into nested `ResourceRef`s, acquiring pool slots,
   reserving capacity) and invokes the `build` closure exactly once.
   Pool/capacity allocations made during this step are held for the
   resource's lifetime — they are NOT released back per consumer.
3. **Per-consumer acquire/release.** Each consumer receives the live
   instance via dep injection. Concurrent vs serialized depends on
   share mode (see table below). The runner records the borrow on
   acquire and decrements the refcount on release.
4. **Last release — close.** When the last consumer's release drops
   the refcount to zero, the runner calls `close()` on the instance
   and releases every pool/capacity allocation back to its pool.
5. **End-of-run safety net.** `runner.shutdownAll()` runs in a
   `finally` after the test loop and force-closes any instances still
   alive, so a crash mid-run can't leak processes/ports.

Build is invoked on the thread of whichever consumer first acquires
the resource (under a per-resource build lock so concurrent first
consumers don't each build their own). Close is called inline at the
last release, on the thread of whichever consumer releases last.

#### Consumer contract: do not close the injected handle

> **Calling `.close()` on a `ResourceRef`-injected handle is never
> correct.** The `T <: AutoCloseable` bound exists so the runner can
> close the instance at end-of-life — it does not authorize consumers
> to do the same.

The handle a consumer receives is **borrowed**, not owned: the runner
owns lifecycle and refcount. A consumer that calls `close()` (often
indirectly, e.g. through Scala's `using { handle => ... }` or a
try-with-resources idiom) closes the underlying instance out from
under every other consumer that hasn't run yet, leading to silent
corruption: the next consumer either sees a half-torn-down service
and produces nonsense snapshots, or the runner double-closes at end
of life.

If you're migrating from a per-test setup/teardown pattern where the
consumer owned the handle, scrub `using` / `Try { ... } finally
handle.close()` calls from any test that takes a `ResourceRef`-injected
parameter. If a per-consumer fresh instance is genuinely required,
declare with `exclusiveResource(...)` instead — that gives each
consumer its own instance to own.

There is no runtime guard for this today (a generic close-guard would
require wrapping arbitrary `T`, which doesn't compose for sealed/final
types). Tests that mis-close are a quiet footgun; treat the contract
as part of the API.

#### Sharing modes

| Declaration | When to use |
|---|---|
| `liveResource(name, deps...) { build }` | Default. One instance, many concurrent readers. Tests promise not to mutate observable state. |
| `liveResourceSerialized(name, deps...) { build }` | One instance, but consumers run **one at a time** (per-instance lock). No reset is called between consumers — state from the previous consumer persists. Use when the resource is read-only at the consumer level but produces snapshot output that's not safe to interleave (shared loggers, multiline report builders). Same fail-keep policy as the default `liveResource`. |
| `liveResourceWithReset(name, deps...) { build } { reset }` | Stateful resource. Runner serializes consumer access (per-instance lock) and calls `reset(handle)` between consumers. Build/close still happen exactly once. |
| `exclusiveResource(name, deps...) { build }` | Each consumer gets its own fresh instance. Equivalent to today's per-test setup/teardown. |

#### Dependency types

Mix freely in the dep list:

- `TestRef[T]` — a prior test's return value (loaded from `.bin`, or
  auto-run if missing).
- `ResourceRef[T]` — another live resource. Refcount-shared; the runner
  resolves transitively.
- `ResourcePool[T]` — the existing pool API (e.g. `resources.ports`).
  The acquired value is **held by the live resource for its lifetime**
  and returned to the pool inside `close()`.
- `ResourceCapacity[N].reserve(amount)` — see Capacity below.

#### Capacity (numeric budgets)

For RAM, CPU shares, GPU memory, etc., declare a `capacity` and reserve
fractions per resource:

```scala
val ram = capacity("ram", 4096.0)  // 4 GB total

val server: ResourceRef[Server] =
  liveResource("server", ram.reserve(1024.0)) { (mb: Double) =>
    new Server(allocatedMb = mb)
  }
```

Capacities are **process-global** — multiple suites declaring `capacity("ram", N)`
share one budget. Override the total at runtime:

- `BOOKTEST_CAPACITY_RAM=8192` env var.
- `--capacity ram=8192` CLI flag.

The runner pre-validates that no single resource exceeds its capacity
total (which would deadlock on acquire). Cross-resource sums are not
validated statically — the runtime acquire path blocks safely if real
demand exceeds capacity.

##### `memoryCapacity` — GC-forcing variant for JVM heap budgets

`capacity` is a logical counter — `release(amount)` makes the slot
immediately available to the next waiter. For non-memory resources
(file handles, port numbers, CPU shares) that is correct: the resource
is genuinely free the moment the counter ticks down.

For **JVM heap** budgets it is not. When a shared live resource closes,
its `close()` drops references but the bytes stay on the heap until GC
runs. Under `-pN` the next consumer's `build` starts the instant
refcount hits zero, and allocates into a heap that is still 100% full
of the previous instance. The JVM then thrashes through a multi-second
GC pause window — long enough to time out Akka HTTP requests or trip
the `GCOverheadLimitExceeded` failsafe — before any actual `OutOfMemoryError`
ever fires.

`memoryCapacity` closes that window. It is identical to `capacity`
except `release` invokes `System.gc()` *while holding the capacity
lock* before notifying waiters:

```scala
// Identical surface; just declare with memoryCapacity instead.
val heap = memoryCapacity("jvmHeap", 1500.0)  // 1.5 GB reserved

val server: ResourceRef[Server] =
  liveResource("server", heap.reserve(1500.0)) { (mb: Double) =>
    new JvmResidentServer(allocatedMb = mb)
  }
```

When `release` returns, the JVM has (best-effort) reclaimed the
previous consumer's heap. The next acquirer allocates into actually-free
memory.

Caveats:

- `System.gc()` is a hint. HotSpot's default GC honours it as a full
  STW collection. Under `-XX:+ExplicitGCInvokesConcurrent` (sometimes
  set with G1/ZGC) it does **not** stop-the-world and the race can come
  back. Document the JVM-flag assumption for callers who rely on it.
- Each `release` adds ~100–500 ms of latency on HotSpot — the cost of
  the forced GC. Acceptable for memory capacities that bracket
  heavyweight live resources; do not use for hot-path resources.
- A `memoryCapacity` and a plain `capacity` declared with the same name
  resolve to the same instance (process-global registry, name-keyed).
  Whichever wins the first call wins the `forceGcOnRelease` flag. Pick
  one form and stick to it for a given name.

#### Failure handling

| Event | Action |
|---|---|
| `build` throws | Consumer FAILs with the cause; partial pool/capacity allocations released; sibling tests still run. |
| `close` throws | Swallowed; allocations released anyway. |
| `reset` throws | Instance invalidated; next consumer triggers a fresh build. |
| Consumer fails on `withReset` | Instance always invalidated (state is unknown). |
| Consumer fails on `SharedReadOnly` or `SharedSerialized` | Instance kept by default. Pass `--invalidate-live-on-fail` to force close + rebuild. |

#### Verbose output

`-v` prints lifecycle events and an end-of-run summary:

```
[build  myTests/server] 110 ms
clientGet ok 142 ms
clientLength ok 1 ms
clientUpper ok 1 ms
[close  myTests/server] 101 ms

# live resources:
  myTests/server: builds=1 closes=1 resets=0 alive=140 ms (build 110 ms, close 101 ms)
```

## Configuration (`booktest.ini`)

Create a `booktest.ini` in your project root:

```ini
# Package prefix stripped from test paths
root = myproject

# Default test group when no arguments given
default = all

# Named groups
all = unit, integration
unit = tests.unit
integration = tests.integration

# Exclude patterns (comma-separated)
exclude = SlowTest, FlakyTest
```

## Running Tests

### With the `do` script

```bash
./do test                        # Run default group from booktest.ini
./do test examples               # Run named group
./do test ExampleTests           # Run specific suite
```

### With SBT directly

```bash
# Run all tests in a suite
sbt "Test/runMain booktest.BooktestMain -v myproject.MyTests"

# Parallel execution with 4 threads
sbt "Test/runMain booktest.BooktestMain -p4 myproject.MyTests"

# Continue mode - only re-run failures
sbt "Test/runMain booktest.BooktestMain -c myproject.MyTests"

# Filter by name pattern (cached transitive deps load from .bin and are not re-run)
sbt "Test/runMain booktest.BooktestMain -v -t model myproject.MyTests"

# Force re-run of transitive dependencies as well (use before benchmarks)
sbt "Test/runMain booktest.BooktestMain -v -r -t model myproject.MyTests"

# Interactive mode (accept/reject snapshot changes)
sbt "Test/runMain booktest.BooktestMain -i myproject.MyTests"

# List tests (tree view)
sbt "Test/runMain booktest.BooktestMain -l --tree myproject.MyTests"

# Show test logs
sbt "Test/runMain booktest.BooktestMain -L myproject.MyTests"

# Review diffs without re-running
sbt "Test/runMain booktest.BooktestMain -w myproject.MyTests"

# Force regenerate all snapshots
sbt "Test/runMain booktest.BooktestMain -S myproject.MyTests"

# Auto-accept all snapshot changes
sbt "Test/runMain booktest.BooktestMain -s myproject.MyTests"

# List orphan snapshot files
sbt "Test/runMain booktest.BooktestMain --garbage"

# Clean orphan files and tmp directories
sbt "Test/runMain booktest.BooktestMain --clean"
```

### CLI Options

| Option | Description |
|--------|-------------|
| `-v, --verbose` | Verbose output |
| `-i, --interactive` | Interactive mode for snapshot updates |
| `-l, --list` | List test cases |
| `-L, --logs` | Show test logs |
| `-t, --test-filter PATTERN` | Filter tests by name pattern |
| `-w, --review` | Review mode (show diffs without running) |
| `-pN` | Parallel execution with N threads |
| `-c, --continue` | Skip tests that passed in previous run |
| `-r, --refresh-deps` | Force re-run of transitive dependencies (default: load from `.bin` if present) |
| `--keep-tmp` | Keep every case's `<case>.tmp/` (default: a case that passed OK and that nothing depends on drops it when it finishes; also `BOOKTEST_KEEP_TMP=1`) |
| `--clean-tmp` | For small disks (also `BOOKTEST_CLEAN_TMP=1`). On top of the default: a passing case that nothing depends on loses its `.log` when it finishes, and at the end of the run each producer that passed, with every dependent that ran in this run passing (transitively, through cases and live resources), loses its `.tmp`, `.bin` and `.log` (a later run that needs its value re-runs it). A FAIL or DIFF keeps everything, and so does the producer of a failing case. `--keep-tmp` wins over it |
| `--min-free SIZE` | Do not start a case while the disk under the output directory has less free space than `SIZE` (`10G`, `512M`, `2048K`, `1T`, bytes, or `5%` of the disk): the case FAILs at once with a `disk budget` message. Default: no check. Also `--min-free=10G` and `BOOKTEST_MIN_FREE=10G`. The check runs only when a case starts and reserves nothing, so under `-pN` set the floor to cover the largest case's writes times N. A result-cache hit is never refused; under `--verify-cache` a refused case leaves its cache entry alone. If the disk cannot be inspected, the run warns once and goes on |
| `-S, --recapture` | Force regenerate all snapshots |
| `-s, --update` | Auto-accept all snapshot changes (DIFF and FAIL) |
| `-a, --accept` | Auto-accept DIFF tests only (not FAIL) |
| `--batch-review` | Sequential interactive review of all failures at end |
| `--tree` | Hierarchical tree display (with `-l`) |
| `--inline` | Show diffs inline during execution (default: at end) |
| `--diff-style STYLE` | `unified` (default) / `side-by-side` / `inline` / `minimal` |
| `--output-dir DIR` | Override output directory (default: `books`) |
| `--snapshot-dir DIR` | Override snapshot directory (default: `books`) |
| `--root PREFIX` | Override `root` from `booktest.ini` |
| `--garbage` | List orphan files in books/ |
| `--clean` | Remove orphan files and tmp directories |
| `--invalidate-live-on-fail` | Force-close shared live resources after a consumer failure (default: keep alive) |
| `--capacity NAME=VALUE` | Override a `capacity(NAME, _)` total at runtime |
| `--setup` | Interactive personal-tool config — writes `~/.booktest` |
| `--view` | Open selected snapshots in `md_viewer` |
| `--md-viewer CMD` | Override `md_viewer` for this invocation |
| `--diff-tool CMD` | Override `diff_tool` for this invocation |
| `--help` | Show help |

### Environment Variables

| Variable | Effect |
|---|---|
| `BOOKTEST_PORT_BASE` | Port pool starting port (default: 10000) |
| `BOOKTEST_PORT_MAX` | Port pool maximum port (default: 60000) |
| `BOOKTEST_PORT_COOLDOWN_MS` | Cooldown between releasing and re-issuing the same port (default: 250). Prevents the kernel from racing a fresh bind against the previous listener's teardown. Set to 0 to disable. |
| `BOOKTEST_CAPACITY_<NAME>` | Override `capacity(name, _)` total (uppercase suffix) |
| `BOOKTEST_DIFF_TOOL` | Diff tool used by `(d)iff` in interactive/review (e.g. `meld`) |
| `BOOKTEST_FAST_DIFF_TOOL` | Fast-diff tool for `(D)` action (default `diff`) |
| `BOOKTEST_MD_VIEWER` | Markdown viewer for `(v)iew` and `--view` (e.g. `retext --preview`) |
| `BOOKTEST_LOG_VIEWER` | Log viewer (default `less`) |

#### External-tool configuration

`diff_tool`, `fast_diff_tool`, `md_viewer`, `log_viewer` are resolved
in this order (later wins):

1. `~/.booktest` (personal, gitignored)
2. `./booktest.ini` (project, committed)
3. `./.booktest` (project-local, gitignored)
4. `BOOKTEST_*` env vars
5. `--md-viewer` / `--diff-tool` CLI flags

Built-in defaults are `diff` / `less` so review still works without
configuration. Run `booktest --setup` to write `~/.booktest`
interactively — typical values are `meld` for `diff_tool` and
`retext --preview` for `md_viewer`.

Example `~/.booktest`:

```ini
diff_tool = meld
fast_diff_tool = diff
md_viewer = retext --preview
log_viewer = less
```

## Snapshot Directory Structure

```
books/
├── .out/                        # Test execution output (gitignored)
│   └── SuiteName/
│       ├── testName/            # Asset dir (t.file()): copied into the committed snapshot
│       ├── testName.tmp/        # Tmp dir (t.tmpDir()/tmpFile()/tmpPath()): scratch, never committed
│       ├── testName.bin         # Return value cache (for dependencies)
│       ├── testName.md          # Test output (raw captured content)
│       ├── testName.txt         # Per-line diff report + status/duration
│       ├── testName.log         # Captured stdout/stderr
│       └── testName.snapshots.json  # HTTP/function snapshots
├── SuiteName/                   # Committed snapshots
│   ├── testName.md              # Snapshot file
│   └── testName/                # Asset directory (images, etc.)
└── cases.ndjson                 # Test results for continue mode
```

### What each `.out/<suite>/<test>.*` file contains

| File | Purpose |
|---|---|
| `<test>.md` | The raw captured test output. This is what gets compared (or copied) to the committed snapshot at `books/<Suite>/<test>.md`. CI snapshot drift is best inspected here. |
| `<test>.txt` | The human-readable diff report (every line with `?` / `.` / `!` markers and side-by-side expected vs actual), followed by a final status/duration line. Mirrors Python booktest's per-test `.txt`. **This is the file CI artifact viewers should land on after a flagged DIFF** — it explains what changed without you having to diff `.md` against the snapshot manually. |
| `<test>.log` | Captured stdout/stderr produced during the test (from `println`, logging, etc.). |
| `<test>.bin` | Cached return value for dependency injection between tests (`@DependsOn` / `test(name, dep)`). Deleted when a test FAILs. |
| `<test>.snapshots.json` | HTTP / function-call snapshots used by `HttpSnapshotting`, `EnvSnapshotting`, `FunctionSnapshotting`. |

## Workflow

1. **Write test** - Create test methods that output to `t.tln()`, `t.h1()`, etc.
2. **Run test** - First run creates snapshot in `books/SuiteName/testName.md`
3. **Review snapshot** - Check the generated markdown file
4. **Commit snapshot** - Add `books/` to git (except `.out/`)
5. **Subsequent runs** - Test output compared against saved snapshot
6. **Update snapshot** - Use `-i` for interactive, `-s` to auto-accept

## Git Configuration

Add to `.gitignore`:

```
books/.out/
```

Commit the `books/` directory with your snapshots - they serve as the expected test output.

## Links

- GitHub: https://github.com/arauhala/booktest-scala
- Original Python booktest: https://github.com/lumoa-oss/booktest