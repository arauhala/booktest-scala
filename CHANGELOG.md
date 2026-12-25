# Changelog

## 0.4.18 (2026-12-25)

### Several case paths of one suite run each case once

Given two case paths of one suite (`booktest Suite/a Suite/b`), booktest ran the
LAST case twice and the first never: each case path set one global name filter,
the last overwrote the others, and the suite was listed once per path. Both runs
reported ok, so a selected case silently did not run. Case paths now select per
suite, and a suite named by several arguments runs once. A case path together
with its whole suite runs the whole suite. One case path alone behaves as before.

## 0.4.17 (2026-12-24)

### `--clean-tmp`: free disk on small machines

0.4.16 removes a passing case's `.tmp` when nothing depends on it. A machine
with a small disk needs more: with `--clean-tmp` (or `BOOKTEST_CLEAN_TMP=1`),
a passing case that nothing depends on also drops its `.log` when it finishes,
and at the end of the run each producer that passed, and whose dependents that ran in this run all passed
(transitively: in A -> B -> C with C failing, A is kept too), drops its `.tmp`,
its stored value (`.bin`) and its `.log`. A later run that needs that value re-runs the
producer. Anything that failed or differed keeps its files, and so does the
producer of a failing case: they are the evidence. It runs at the end of the
run, after every live resource is closed, so no resource loses its files while
it is open. `--keep-tmp` wins over it. Off by default.

### A consumer of a cached producer gets the producer's value

Under the result cache (`-C`), a consumer whose cache entry missed while its
producer's entry hit failed with "auto-run but produced no cached value": a
cache hit runs nothing, so it returned no value. On a fresh checkout (a CI
runner, where `.out` is not committed) the producer's `.bin` was not on disk;
with `.out` kept from an earlier run it was, but the consumer never reads the
`.bin` of a case scheduled in this run, since it may come from different
inputs. Now a producer whose value a consumer needs always runs for real. A
producer nobody needs a value from stays a cache hit.

### `--min-free`: do not start a case on a nearly full disk

A run that fills its disk fails a case somewhere arbitrary, leaves half-written
output, and takes the next job on the box down with it. With `--min-free 10G`
(or `BOOKTEST_MIN_FREE=10G`; also `512M`, `1T`, plain bytes or `5%` of the
disk; `--min-free=10G` works too), the runner checks the free space under the
output directory before each case starts. Below the floor the case is not started and FAILs at once with
`disk budget: 3.1 GiB free under ..., below --min-free 10G (10.0 GiB); not
started`, and the run prints the reason once up front. A run started on a full
disk fails in seconds and says why. A result-cache hit writes nothing and is
never refused, and under `--verify-cache` a refused case leaves its cache entry
alone (it did not run, so it proves nothing about the key). A refused case
releases its live-resource reservations, as a cache hit now does too. If the
disk cannot be inspected, the run warns once and goes on. The check runs only
when a case starts and reserves nothing: under `-pN`, set the floor to cover the
largest case's writes times N. Off by default.

### Warnings: flag a suspicious number without failing the case

Performance numbers under `-pN`, GC pauses and other load are too noisy to
assert on, so they were written as info lines, where a regression is invisible
unless someone reads every book. A warning keeps the run green and the book
stable while making the number impossible to miss:

- `t.warnOver(label, value, max, unit)` / `t.warnUnder(label, value, min, unit)`:
  write `label: value unit` as an info line, and warn when the threshold is
  crossed (the line then ends in `(WARNING: over 250 ms)`).
- `t.warnln(condition, message)`: like `assertln`, but warns instead of failing.
- `t.warn(message)`: a free-form warning; writes nothing into the book.

None of these changes the number of lines in the book (newlines in warning text
become spaces), so a warning never turns into a DIFF. A value that is not a
number always warns. The console counts warnings after each verdict (`ok 120 ms,
2 warnings`) and lists them after the summary. Every run rewrites
`books/.out/warnings.md` and `warnings.json` (empty when there were none) with
each warning's case, message, value and threshold, and the run's time, thread
count and JVM, for a person or an agent to follow up. Cases skipped by the
result cache or `-c` keep their previous warnings in the report, marked as not
re-checked. `TestResult.warnings` and `RunResult.warnings` carry them in code.

Behaviour change: a cache hit's result is now named by path, like an executed
case (`booktest/test/Suite/case`, not `booktest.test.Suite/case`), in
`TestResult.testName`, the summary and the case reports. Scripts that parse
result names see one form for every case.

### Output that disappears at the end of a section or of the book is a DIFF

A snapshot did not notice output that went missing in two places:
- at the end of the book: the snapshot reader was closed without checking for
  lines it had not reached, so any number of trailing lines could vanish;
- at the end of a section: the blank line written before a heading is an info
  line, so it consumed the missing line as a tolerated info mismatch, and the
  heading's seek then skipped whatever was left.

So a check printed last in a book or a section could be deleted and the case
still passed. A line followed by plain text was already caught.

Now the non-blank snapshot lines the output skipped in either place make the case
DIFF, unless another part of the output printed them, and the report lists them
with a `-` marker and where they went missing. They are judged at the end of the
test, because a heading's seek wraps around and sections may come in another
order: a reordered book with nothing missing stays OK, and a section really
dropped from a reordered book is DIFF. Blank lines never count.

A line written without a newline (`t(...)` / `i(...)`) right before a heading
still owns its snapshot line, so unchanged output stays OK.

Behaviour changes that can turn a green book red:
- fewer info lines than the snapshot has at the end of a section or of the book
  (extra ones stay OK);
- a test whose output became empty, against a non-empty snapshot.

Measured on a large downstream suite before the change: 0 of 2,921 passing
books had a section shorter than its snapshot (one gate run, 10 days old). It
was a static comparison of snapshots with the run's output, not a run of this
code.

Reordering has one limit, unchanged by this: the seek wraps around only while
the cursor is inside the snapshot, so printing the snapshot's last section
before others is DIFF.

Known gaps, not addressed here: a tested line replaced by an info line still
passes; `anchor`, `seekPrefix` and `jump` still skip snapshot lines silently;
and extra info lines shift the comparison, so they can make a line dropped
later, even in another section, count as printed.

Tested in `test/DroppedOutputTest`: the last line, the last two lines, a
section's last two lines before a heading, a line before a blank line, and a
middle line as a control. The first three passed before this change. Also
covered: a heading right after a line without a newline, from `t` or `i`, stays
OK on unchanged output, sections swapped with nothing missing stay OK, and a
section dropped from a reordered book is DIFF, naming only that section. A
section dropped before another section with the same heading is DIFF too (found
in review before release: the check looked for the heading one line earlier
than the seek does).

## 0.4.16 (2026-12-10)

### A passing case that nothing depends on drops its `.tmp` as soon as it finishes

Every case's `<case>.tmp/` used to stay until the end of the run, and until the next
run of that case. A suite that builds a database per case kept all of them, so a
large run could fill the disk.

A case's `.tmp` is now removed right after it finishes when all of these hold:
- it passed OK (a DIFF or FAIL keeps it for inspection);
- no case of its suite declares it as a dependency, and no live resource is built
  from its value. This checks the WHOLE suite, not the selected cases, because a later
  `-C`, `-c` or filtered run can run a consumer whose producer is skipped, and the
  consumer then reads the producer's stored value, often a path into its `.tmp`;
- `--keep-tmp` (or `BOOKTEST_KEEP_TMP=1`) is not set.

If the `.tmp` cannot be removed (a lingering writer, an open engine), it is kept
with a warning; the case's verdict is unchanged and the run continues.

A case without a suite object (none in the runner today) keeps its `.tmp`. The
`.tmp/.snapshots` cache of `t.snapshot` goes with it, which costs rerun time only.
Tested in `test/LeafTmpCleanupTest`, including perturbation runs: with the delete
disabled, the leaf check fails; with the dependents check disabled, the producer,
consumer and live-resource checks fail.

## 0.4.15 (2026-09-28)

### Fix: the scheduler could falsely accuse a run of a circular dependency

`runTestsParallel` computed `ready` under `schedulerLock`, released the lock, and
then read `inProgress` and `completed` UNLOCKED to decide whether the run was stuck.
If `ready` was empty because everything was in flight, and the last in-flight case
completed in that window, the check saw a STALE empty `ready` beside a genuinely
empty `inProgress` and aborted the run with

    IllegalStateException: Circular dependency detected or missing dependency

while the tests that had just become ready never ran. The completion hand-off
(`inProgress -= name; completed += name`) was already atomic; the OBSERVATION was
not — and reading a `mutable.Set` unlocked while another thread writes it is a
visibility race besides.

`ready` and the stuck verdict are now decided in one critical section.

Seen once on a 2-core CI runner under `-p4` and never locally, which is the shape of
a race whose window is a few instructions: a re-run of the same commit passed. It was
found while investigating that flake, not by it — the flake was blamed on an
unrelated commit first.

## 0.4.14 (2026-09-27)

### Fix: a fatal throwable could not fail the run

`OutOfMemoryError` inside `TestCaseRun.getTestOutput` killed a case's thread on
aito-core's iodf suite at `-Xmx4g`. The message was printed — and the run CARRIED
ON. Later cases reported `ok`, the killed cases' books were left half-written, and
the exit code stayed 0. Three such escapes in one run, all reported, run green. A
half-written book is worse than a missing one: the result cache can accept it as
evidence for a case that never finished. (The same run then hung for three hours
holding a machine-wide build lock; liveness is tracked separately.)

The gap is NOT the case-level catch, which is where this was first assumed to be.
A case whose body throws a `VirtualMachineError` already failed — proved by running
the new test against unfixed code. What escaped had no case around it:
`getTestOutput` runs on the output-finalisation path, outside any case's `try`, so
no case-level catch could ever see it.

So a fatal throwable reaching a thread's top level is now LATCHED process-wide by
the default uncaught handler, and `BooktestMain` reads that latch after
`printSummary`: a non-empty latch fails the run, names each escape, and says
plainly that books written by a killed case may be incomplete and must not be
accepted. A latch, not a counter, because no later success can retract an escape
that already happened.

The case-level catch is also widened, from `NonFatal` to
`NonFatal || VirtualMachineError`, so an in-body fatal names its case in that
report. Deliberately NOT widened to `Throwable`: `ControlThrowable` is neither, and
Scala compiles `return` inside a closure into `NonLocalReturnControl` — catching it
would silently change what a test body's `return` does.

### And it could HANG rather than fail

The same defect had a worse face. `TestRunner.runTestsParallel` submits each case to
a pool and the scheduler polls `reportQueue` for one Completed message per case, with
NO timeout. The worker's catch was `NonFatal`, so a fatal error skipped BOTH
`reportQueue.put` calls and the scheduler polled `Thread.sleep(10)` forever.

Measured: three hours, holding a machine-wide build lock, while `--status` reported
nothing running. Thread dumps 30 s apart showed the same frame
(`runTestsParallel$2`, `Thread.sleep`) with CPU creeping — a live poll loop, not a
deadlock — and the heap only 767 MB into a 4 GB ceiling, so the hang outlived the
memory pressure that started it. The suite-level path was never affected: it uses
`Future.get()`, and `FutureTask` catches `Throwable`.

Reporting is now unconditional in a `finally`, not conditional on enumerating which
throwables to catch — enumeration is what failed. Whatever escapes next still ends
the scheduler's wait, and the synthetic result says the case's book may be incomplete
rather than quietly passing.

`FatalErrorTest` pins all three properties: an in-body fatal fails its case and is
latched, an off-case fatal (spawned thread) is latched with no case to attribute it
to, and a non-local return still returns its value. `withFatalEscapesIsolated`
scopes the latch for these tests, restoring any pre-existing entries, so a
synthetic trip cannot fail the run that tests it — nor hide a real escape.


## 0.4.13 (2026-08-24)

### Fix: manifest reader corrupted case names containing spaces

The manifest stores `<name> <digest>` space-separated, and the loader split on
the FIRST whitespace. booktest case names are frequently notebook-style
sentences ("openLinked resolves linked attrs via data"), so every name with a
space was mis-parsed — its entry lost on reload — and a `--require-cache` job
failed on exactly those cases while every space-free case passed. Found on a
real 814-case manifest: one failing case out of 814, wedged an entire CI run.

The digest is a fixed 64-hex token with no whitespace, so the reader now parses
it as the LAST whitespace-delimited token and keeps everything before it as the
name. The write format was already correct, so existing manifests parse
correctly with no regeneration.

`manifestRoundTripsNamesWithSpaces` pins it.


## 0.4.12 (2026-08-24)

### Feature: exclude build metadata from the cache key (`booktest.cache.excludePaths`)

A generated `BuildInfo` class typically embeds a build timestamp or the git
revision — inputs that do NOT affect whether a test passes but DO change the jar
every build. Worse, a consumer that COMMITS its manifest changes the commit,
which changes the git-derived `BuildInfo`, which would invalidate the manifest
on the very commit that carries it — a circular self-invalidation.

Set `-Dbooktest.cache.excludePaths=<comma-separated internal-name prefixes>`
(e.g. `com/acme/buildInfo/`) and those classes are dropped from the classpath
digest. Sound because a real code change still shows up in the real classes;
only the non-semantic metadata is ignored. Set it identically at generation and
verification (a committed `.sbtopts` is the natural home), or the two keys
differ.

`excludedPathsAreIgnoredInTheKey` pins it: an excluded class changing does not
move the key, a real class changing does, and with no exclusion configured the
metadata change is visible again.


## 0.4.11 (2026-08-24)

### Fix: mixing parallelism levels in one manifest wiped evidence

Parallelism was part of the SHARED environment digest. A real CI run executes
the `-p4` sweep and then `-p1` serial guards (suites excluded from the parallel
sweep because of process-wide cache races) against ONE manifest — and because
the two runs had different shared digests, the second cleared the first's
entries (`CacheManifest` drops all entries when the shared digest changes, by
design). On a real consumer this silently reduced a 705-case server manifest to
59 and an 807-case core manifest to 10.

Parallelism affects whether a *case* passes, not the whole run, so it is now
part of the per-case digest. One manifest can hold the `-p4` sweep and the
`-p1` guards side by side, each case tied to the `-p` it ran at, while a pass
cached at one `-p` is still never honoured for a run at another.

`mixedParallelismManifestDoesNotSelfWipe` pins it.


## 0.4.10 (2026-08-23)

### Fix: the cache key still depended on how the BUILD TOOL was installed

`java.class.path` under sbt is literally `sbt-launch.jar`, so the launcher's
bytes were part of the key. They depend on how sbt was installed — a CI runner
downloading 1.10.5 versus a developer on nixpkgs' 1.12.11 — while both build
identical code with the same compiler, pinned by `project/build.properties`.
Every cache entry was therefore machine-specific for a reason unrelated to the
code under test.

Measured on a real consumer: of 121 classpath entries, this was the ONLY
genuine difference between a laptop and a runner. Excluding it makes both
halves of the key agree across machines — verified before release by applying
the rule to per-entry digests captured on both: 119 entries each, identical key,
and all 181 per-suite closure digests already matched.

### Fix: an unreadable classpath entry silently contributed NOTHING to the key

0.4.9 hashes jars by content, but wrapped the read in a `Try` that yielded
`None` on failure — so any classpath file that is not a readable zip was
silently dropped from the key, and changes to it could never invalidate the
cache. A stale pass waiting to happen, and invisible. It now falls back to
hashing the raw bytes.

### Fix: a run could die without saying why

The runner catches `NonFatal`, which by design does not catch
`OutOfMemoryError` and friends. On that path the log capture is never torn
down, so the JVM's own uncaught-exception trace goes to `System.err` — which is
still that thread's capture buffer. Runs died with no stack trace, no summary
and no clue. Uncaught throwables now go to the real console, bypassing any
capture.


## 0.4.9 (2026-08-23)

### Fix: the key was machine-specific, because jars were hashed as FILES

A cache entry written on a laptop could never be accepted on a CI runner —
which is the entire point of `--require-cache` — and the reason was subtle
enough to survive several rounds of guessing.

booktest keys on the runtime classpath, read from the CLASSLOADER. Under sbt's
`runMain` that classpath contains freshly PACKAGED jars of the project's own
code (in `target/bg-jobs/`), and jar bytes are not reproducible across
machines: zip entry order follows directory traversal, and compression settings
and metadata vary. So the key differed even though the compiled code did not.

Measured on a real consumer: all 117 classpath entries from sbt's own view were
byte-identical between a developer machine and a runner — every class file in
all 8 modules — and the key still differed. The packaged jar
`episto-core_2.12-0.1.0.jar` was `5f210db7…` on CI and `9b3eecaa…` locally.

Jars are now hashed by sorted (entry name, entry contents) instead of file
bytes. Same measurement with the fix: `8e40c132…` on both. Costs ~1.8s per run
on a 97 MB classpath, against the test time it exists to save.

`jarDigestIgnoresPackaging` pins it: two jars built from identical content with
different entry order, compression level and timestamps must produce the same
digest, while changing one byte inside an entry must still change it.


## 0.4.8 (2026-08-23)

### Fix: concurrent captures corrupted stdout, silently losing output

Every multi-suite `-pN` run printed no `N/N test succeeded` summary. That looked
like a missing feature; it was lost output.

`LogCapture` redirected process-wide `System.out` while saving "the original"
per instance, so concurrent captures interleaved and one of them restored
*another capture's* stream. From then on everything written to `System.out`
landed in a buffer nobody reads. Per-test result lines survived because they go
through the runner's own stream, captured before any redirection — which is why
only the summary vanished and the cause looked cosmetic.

Fixed by removing the save/restore step rather than synchronising it: one
multiplexing stream is installed once and never restored, dispatching to a
per-thread sink and falling back to the console. Nothing shared and mutable is
left to race on. The thread-local is inheritable, so a test that spawns threads
still has their output captured with it, and captures nest correctly.

If you print from test code and want it captured, use `System.out.println`:
scala's `Console` caches its stream at first use and bypasses the multiplexer.


## 0.4.7 (2026-08-23)

### Feature: content-addressed result cache (`-C` / `--require-cache`)

A cache entry records that a case **passed for a given input hash**, so a later
run that hashes to the same value can skip it — the Bazel / Gradle build-cache
idea. The point is to let a PR be accepted on the proof that the suite passed
locally, while master and deployment keep running everything.

```bash
booktest -C                 # local: skip what is provably unchanged
booktest --require-cache    # CI: refuse to run; accept the proof or fail
booktest --verify-cache     # nightly: run for real, audit the claims
```

**An entry is a cache with a fallback, never an authority.** Absent, malformed,
unreadable, or a different key all mean *run the test*. There is no code path
where a bad entry means "passed".

The key has two halves: a shared half (main code + dependency jars,
locale/timezone, `-p`) and a per-case half covering that case's accepted
snapshots plus **the test code its suite reaches**, followed transitively
through the class-file constant pool. So editing one test file re-runs that
suite rather than the whole module — measured on this repo, an edit to one
suite re-ran 4 of 128 cases and served the other 124 from cache. Cross-module
isolation is free: the classpath *is* the module closure.

The key is **portable by construction** — derived from content only, never from
absolute paths, mtimes, or classpath order — which is what lets an entry written
on a laptop be honoured on a CI runner with different paths and a fresh
checkout. Content-hashing the whole classpath costs ~0.6s once per run on a
170 MB classpath.

Entries live in one committed `_test-cache.manifest` per snapshot root, not a
file per case: at ~2,400 cases a per-file layout would turn a four-file PR into
a 2,400-file diff, and any two concurrent PRs would conflict in all of them.

`-c` and `-C` are siblings on purpose: `-c` skips what passed in the **last
run**, `-C` skips what passed for **these inputs, ever**.

Nothing degrades quietly — an undiscoverable classpath, or a suite whose
compiled class cannot be found, *refuses* with an explanation rather than
falling back to a constant, because a key that does not depend on the code
answers "cached" for code it has never seen.

Parallel runs (`-pN`) use the cache exactly like sequential ones — worth
stating because they take a separate execution path internally, and the first
cut of this feature silently bypassed it there.

**`--require-cache` is for pull requests only.** A merge commit's tree differs
from the PR head whenever the base has moved, so no entry can exist for it and
nobody can produce one ahead of time. Run master with `-C`.


## 0.4.6 (2026-06-06)

### Fix: separate tmp dir from asset dir (tmp files no longer leak into Git)

`tmpDirPath` (`tmpDir()`/`tmpFile()`/`tmpPath()`) resolved to the **same**
path as the asset dir (`file()`, images, graphs): `books/.out/<suite>/<test>/`.
Because `updateSnapshot` copies the entire asset dir into the committed
`books/<suite>/<test>/`, every scratch file written via `tmpFile()` — plus
the internal `.snapshots` compute cache — got swept into Git on the next
snapshot accept.

This restores Python booktest's layout, where the tmp dir carries a `.tmp`
suffix to keep it out of the committed asset dir:

- `tmpDirPath` is now `books/.out/<suite>/<test>.tmp/` (was `<test>/`).
- `assetsDir` stays `books/.out/<suite>/<test>/` — only its contents are
  committed; `file()` is for files meant to reach Git (images embedded in
  the report markdown).
- `clearTmpDir()` now purges both the asset dir and the tmp dir before a
  re-run, matching Python's `start()` (rmtrees `out_dir_name` and
  `out_tmp_dir_name`).
- `--garbage`/`--clean` now recognize `<test>.tmp/` working dirs.

## 0.4.5 (2026-06-01)

### Feature: `--setup` and external-tool configuration

Closes a Python-parity gap: `diff_tool` and `md_viewer` (and friends)
were unreachable except through `BOOKTEST_*` environment variables.

- New `--setup` subcommand prompts for `diff_tool`, `fast_diff_tool`,
  `md_viewer`, `log_viewer` and writes `~/.booktest`.
- New `ToolConfig` resolves tools in the same order as Python booktest:
  `~/.booktest` → `./booktest.ini` → `./.booktest` → `BOOKTEST_*` env →
  built-in default. CLI flags `--md-viewer CMD` / `--diff-tool CMD`
  override for a single invocation.
- New `--view` subcommand opens the selected snapshots in `md_viewer`.
- `SnapshotManager.runTool` now consults `ToolConfig` instead of just
  env vars, so `(d)iff`, `(v)iew`, `(l)ogs`, and `(D)fast-diff` actions
  in interactive (`-i`) and review (`-w`) modes honor a project-wide
  `meld` / `retext --preview` setup.

Typical use: `booktest --setup` once, picking `meld` and `retext
--preview`; thereafter `-i` opens diffs in Meld and views in ReText.

## 0.4.4 (2026-05-18)

### Feature: `memoryCapacity` — GC-forcing variant of `capacity`

`capacity(name, total)` is a logical counter: `release(amount)` makes
the slot available to the next waiter the instant the count ticks down.
That contract subtly breaks for **JVM heap** budgets — `release`
decrements the counter but the previous consumer's bytes are still on
the heap until GC runs, and the next consumer's `build` allocates on
top of them. Reproducible failure mode under `-pN`: two test classes
each owning a 1.5 GB shared in-process server on a 2 GB JVM thrash
through a multi-second GC window between consumers, surfacing as Akka
HTTP timeouts or `GCOverheadLimitExceeded` (not OOM).

New `memoryCapacity(name, total)` on `TestSuite` (and
`ResourceManager.memoryCapacity`) declares the same kind of numeric
budget but invokes `System.gc()` *while holding the capacity lock*
before notifying waiters. When `release` returns, the JVM has
(best-effort) reclaimed the previous consumer's heap.

```scala
val heap = memoryCapacity("jvmHeap", 1500.0)

val server: ResourceRef[Server] =
  liveResource("server", heap.reserve(1500.0)) { (mb: Double) =>
    new JvmResidentServer(mb)
  }
```

Caveats: `System.gc()` is a hint — HotSpot's default GC honours it but
`-XX:+ExplicitGCInvokesConcurrent` (sometimes set with G1/ZGC) does
not. Each release adds ~100–500 ms of latency on HotSpot; use for
memory-bracketed live resources, not hot-path resources. Plain
`capacity` is unchanged.

### Fix: `-t`-filtered runs no longer re-execute cached transitive dependencies

A run scoped with `-t pattern` previously expanded the filter to include
every transitive dependency unconditionally, so a 4-hour state-builder
test with a fresh `.bin` cache would re-execute on every invocation of
its consumer. This diverged from Python booktest's build-system
semantic, which loads cached deps from disk and only runs them when the
cache is missing.

Filter expansion is now cache-aware (`expandSelectionWithMissingDeps`
in `TestRunner`): a transitive dep is added to the run list only if (a)
it matches the filter, (b) `-r` / `--refresh-deps` is set, or (c) its
`<output>/.out/<suite>/<dep>.bin` is missing. Otherwise the consumer
loads the producer's value from disk via `resolveDependencyValue` and
the producer is not run.

- New `-r` / `--refresh-deps` flag forces every transitive dep to
  re-execute (use before benchmarks, or when you suspect upstream state
  is stale).
- `resolveDependencyOrder` now silently skips deps that exist in the
  suite but were filtered out as cached, instead of throwing
  `Dependency '...' not found`. Genuinely unknown names still throw.
- The pre-pass in `runMultipleSuites` (`scheduledInThisRun`,
  live-resource refcount reservation) uses the same expansion, so the
  cache-fence and refcount stay in sync with what actually runs.

New meta-suite `RefreshDepsTest` covers all three branches: cached dep
is loaded from `.bin`, `-r` forces a re-run, and a missing `.bin`
auto-includes the dep without `-r`.

### Fix: path-resolved test selection uses exact match (not substring)

When a CLI argument resolved to `SuiteName/testCase` (e.g. running
`InvoicePerf/state-10M`), the test name was being substring-matched, so
`state-10M` also picked up `optimized-state-10M` and any other test
whose name contained the target as a substring.

Path-resolved selections now use exact equality. The grep-style `-t`
flag keeps substring matching for convenience. Internally, this is a
new `RunConfig.exactFilter` flag that `BooktestMain` sets when the
filter comes from path resolution (the `SuiteName.testCase` split path
in argument resolution).

New meta-suite `FilterAndDependencyTest` covers exact-vs-substring,
auto-inclusion of dependencies under filtered runs, and `.bin`
fallback for filtered-out dependencies.

## 0.4.2 (2026-04-29)

### Fix Issue 1: live-resource consumers could outrun their transitive TestRef producers under -pN

The parallel scheduler's readiness predicate (`runTestsParallel`)
only walked a test's *immediate* `tc.dependencies` strings, treating
any name that wasn't in `testMap` as "must be a live resource,
materialized on demand" — and dispatching the consumer as ready
without waiting for the producer tests that the live resource
transitively reads. Combined with the disk `.bin` fallback in
`loadDependencyValue`, this let the consumer's resource build
closure resolve the producer from a *prior* invocation's `.bin`
while the in-run producer concurrently called `clearTmpDir()` and
recreated its state. The Aito Core integration project hit this as
sporadic `NoSuchObjectException: invoices not found` at `-p2`. See
the full anatomy in `.ai/plan/task-graph.md` (Issue 1).

Two complementary fixes, both shipped:

- **Fix A — producer-aware readiness predicate.** New
  `LiveResourceManager.transitiveTestProducers(deps)` walks every
  registered live resource reachable from the consumer's
  `tc.dependencies`, recursing through nested `ResourceDep`s, and
  returns the names of every `TestDep` encountered. The parallel
  scheduler now waits for that producer set to complete before
  considering a test ready, in addition to the immediate-deps set.
- **Fix B — cache run-set awareness.** `loadDependencyValue` now
  consults a `scheduledInThisRun: Set[String]` populated by the
  pre-pass and refuses to fall back to disk `.bin` when the
  requested dep is scheduled to run in this invocation. The
  in-memory cache (which Fix A guarantees is populated by the time
  the consumer reads) is the only valid source for in-run
  producers; disk reflects a prior invocation. `--continue` and
  cross-invocation use cases keep their disk fallback.

New meta test `LiveResourceProducerOrderingTest` reproduces Issue 1
deterministically — a producer with a 500ms sleep, a unique-per-run
path, and a stale `.bin` from the prior run — and asserts the
consumer always sees the in-run producer's path under `-p2`.

### Fix Issue 2: failure logs now surface dep-resolution and live-resource lifecycle

Race-class failures previously surfaced as a `NoSuchObjectException`
or `None.get` deep in user code, with no signal pointing at the
booktest-internal cause. Diagnosing took eyeball-on-thread-IDs
work. Booktest had every piece of information needed; it just
didn't print it.

This release adds a structured event bus and an always-on bounded
ring buffer that captures lifecycle events from the runner and the
live-resource manager. Events: `SchedReady`, `DepResolve` (with
`source` ∈ memory / bin / miss / miss-pending / bin-error), `TaskRun`
(producer or live-resource build), `TaskAcquire`, `TaskRelease`,
`TaskReset`, `TaskClose`, `TaskEnd`. Every live-resource event
carries an identity hash (hex of `System.identityHashCode`) so the
trace disambiguates "same handle as the previous event" from
"different handle."

When a test fails or DIFFs at `-pN ≥ 2`, the runner automatically
appends a "Trace context for ..." block to the result's `diff`,
populated from the ring buffer for that test plus its transitive
resources and producers. CI artifact viewers and end-of-run diff
sections see the full chronological event stream without re-running
with `--trace`.

Opt-in extras:

- `--trace` / `BOOKTEST_TRACE=1` writes the same events to
  `<output-dir>/.booktest.log` as a thread-tagged human-readable
  log, ready for grep.

New meta test `TaskTraceTest` verifies the event stream and the
auto-attached failure block.

### Public API additions

- `class TraceEvent` ADT (`SchedReady`, `DepResolve`, `TaskRun`,
  `TaskAcquire`, `TaskRelease`, `TaskReset`, `TaskClose`, `TaskEnd`).
- `trait TaskTrace` with `def emit(e: TraceEvent): Unit`.
- `class RingBufferSink`, `class LogfileSink`, `class BroadcastTrace`.
- `LiveResourceManager.transitiveTestProducers(deps)`.
- `TestRunner.traceBuffer: RingBufferSink` (for meta-tests).
- `RunConfig.trace: Boolean` (CLI: `--trace`; env:
  `BOOKTEST_TRACE`).

This is Phase 1 of the unified Task Graph plan
(`.ai/plan/task-graph.md`). Phase 2 will collapse the
test/live-resource execution paths into a single `TaskEngine`; this
release intentionally keeps the public API and code shape minimal.

### Fix lost-write race in DependencyCache and harden adjacent maps

`DependencyCache.memoryCache` was an unsynchronized `var Map[String, Any]`.
Under `-pN`, two workers calling `put` concurrently each read the same
baseline map, appended their own entry, and wrote the result back —
silently dropping whichever write landed first. Symptoms were
non-deterministic: `Dependency 'X' failed when auto-run`, missing
producer values in consumer chains, sporadic `None.get` on cached
values, and downstream "table not found" / "items not found" failures
in resource-heavy suites.

Fixed: every `DependencyCache` read and write now goes through a
`synchronized` block, with double-checked publication on `getOrLoad`
so a slow `.bin` read doesn't stall the cache.

Same defensive shape applied to the per-test snapshot managers that
held unsynchronized `var` maps — `EnvSnapshotManager`,
`EnvMockManager`, `FunctionSnapshotManager`, `FunctionMocker`,
`HttpSnapshotManager` — and to `ResourceManager.register` / `pool` /
`releaseAll` and `LockPool.release`. None of these is normally hit
by multiple threads in routine use, but they shared the same
"copy-on-write a `var Map` without a lock" pattern that was the bug
above.

New meta test `DependencyCacheConcurrencyTest` stress-tests the cache
from 16 writers + 8 readers and asserts no put is lost or corrupted.

### Full stack traces for booktest-internal failures

Race conditions and other framework-internal errors previously
surfaced as one-line `${e.getMessage}` summaries from the parallel
worker, the setup/teardown hooks, and `beforeAll` / `afterAll`. The
call site was lost. Every catch path in `TestRunner` now prints the
full stack trace (via `formatStackTrace`) into the test's `.md`
output and `.txt` diff report, so failures only seen under `-pN` are
diagnosable from CI artifacts.

### CI runs meta tests under -p4

The workflow already ran examples both sequentially and under `-p4`,
but meta tests only ran sequentially. Added a parallel meta-test step
so race regressions in the framework are caught at PR time, not in a
downstream consumer.

### `<test>.txt` matches Python booktest

`<outDir>/.out/<suite>/<test>.txt` previously contained only a one-line
`Test 'X' completed in Xms` summary, so CI artifact viewers landing on
it after a flagged DIFF showed nothing useful. It now mirrors Python
booktest: the full per-line diff report with `?` / `.` / `!` markers
and side-by-side expected vs actual, followed by the status/duration
line. The data was already built up in memory (`diffReportBuffer`) — it
just wasn't being persisted.

### Live resource docs: lifecycle and consumer-borrow contract

Added explicit "Lifecycle (runner-managed)" and "Consumer contract: do
not close an injected handle" sections to USAGE.md, llms.txt, and
CLAUDE.md. Lifecycle walks build → first acquire → per-consumer
borrow → last release → close → shutdownAll safety net. The contract
section makes the implicit `T <: AutoCloseable` rule explicit: the
bound exists for the runner; consumers borrow, never own.

No runtime close-guard for injected handles yet (requires per-handle
opt-in wrapping; deferred until requested).

## 0.4.1 (2026-04-28)

### Hardening from real-world parallel use

Driven by the aito-core migration to 0.4.0 — issues surfaced under
`-p2`/`-p4`/`-p8` after a clean sequential migration.

- **`liveResourceSerialized(name, deps...)(build)`** — new sharing mode
  for "shared, but consumers run one at a time, no reset closure
  required". Sits between `liveResource` (concurrent readers) and
  `liveResourceWithReset` (serialized + reset + always-invalidate-on-fail).
  Useful for resources that are read-only at the consumer level but
  produce snapshot output that's not safe to interleave.
- **PortPool rotation + cooldown**. `resources.ports` previously always
  returned the lowest-numbered free port and used a non-`SO_REUSEADDR`
  probe, which under `-pN` could re-issue a just-released port before
  the kernel had finished tearing down the previous listener — the next
  Akka/Netty bind on that port would then fail with `BindException:
  Address already in use`. The pool now:
  - prefers ports never used (then longest-released) over the lowest
    free port, so port reuse rotates organically;
  - applies a cooldown between release and re-issue (default 250ms,
    `BOOKTEST_PORT_COOLDOWN_MS=N` to override; `0` disables);
  - probes with `SO_REUSEADDR=true` and an explicit bind so the probe
    matches what most server libs do at bind time.
- **Errors no longer abort the batch**. `runTestCase` previously caught
  only `Exception`, so a test throwing an `Error` subclass (e.g.
  `NotImplementedError`, `AssertionError`) escaped into the suite-level
  loop and prevented every test queued after it from running. The catch
  is now `NonFatal`, and the diff message unwraps reflection's
  `InvocationTargetException` so reports show the underlying cause
  instead of `failed with exception: null`.

## 0.4.0 (2026-04-26)

### Live resources

A new `liveResource(name, deps...) { build }` declaration on `TestSuite`
shares an expensive-to-build `AutoCloseable` (database, HTTP server,
process) across many test consumers. Three sharing modes:

- `liveResource(...)` — default. One instance, many concurrent readers.
- `liveResource.withReset` (`liveResourceWithReset(...) { build } { reset }`)
  — shared instance, runner serializes consumer access and calls `reset`
  between consumers. Build/close happen once.
- `exclusiveResource(...)` — each consumer gets its own instance.

Consumers receive the live object directly:

```scala
val server: ResourceRef[StringServer] =
  liveResource("server", state, resources.ports) {
    (s: String, port: Int) => new StringServer(port, s)
  }

test("clientGet", server) { (t: TestCaseRun, http: StringServer) =>
  t.tln(s"GET /echo -> ${http.get("/echo")}")
}
```

Dependencies in a `liveResource` declaration mix freely:
- `TestRef[T]` — a previous test's return value (loaded from `.bin`).
- `ResourceRef[T]` — another live resource (refcount-shared).
- `ResourcePool[T]` (e.g. `resources.ports`) — held for the resource's
  lifetime, released into the pool on close.
- `ResourceCapacity[N].reserve(amount)` — see Capacity.

### Capacity (numeric budgets)

`ResourceCapacity` allocates fractions of a numeric total (e.g. RAM in MB,
CPU shares). Declared per suite, but global per name:

```scala
val ram = capacity("ram", 4096.0)  // 4 GB total

val server: ResourceRef[Server] =
  liveResource("server", ram.reserve(1024.0)) { (mb: Double) => ... }
```

Override at runtime:
- `BOOKTEST_CAPACITY_<NAME>=8192` env var.
- `--capacity ram=8192` CLI flag.

### Lifecycle, scheduling, and failure handling

- **Refcount-based teardown**. The runner pre-reserves the transitive
  closure of each test's live-resource deps so nested resources stay
  alive across all consumers, then releases each (leaf-last) when the
  test ends.
- **Locality-aware scheduler**. Sequential mode groups consumers of the
  same resource adjacent. Parallel mode ranks ready tests so already-alive
  resources are drained first. Suites with `resourceLocks` are serialized
  inside the parallel scheduler for deterministic order.
- **Capacity validation pre-pass**: any single resource's reservation
  exceeding its capacity total fails fast with a clear message.
- **Lifecycle telemetry**: `-v` prints `[build name] ms`, `[close name] ms`,
  `[reset name] ms`, plus an end-of-run "live resources" summary table
  (builds/closes/resets/alive ms per resource).
- **Failure semantics**:
  - `build` throws → consumer fails clearly with the cause; sibling tests
    still run; partially-acquired pool/capacity allocations are released.
  - `close` throws → swallowed; allocations released anyway.
  - `reset` throws → instance invalidated; next consumer triggers a fresh
    build.
  - Consumer fails on `withReset` → instance always invalidated.
  - Consumer fails on `SharedReadOnly` → instance kept by default. Pass
    `--invalidate-live-on-fail` to force close + rebuild after any
    failure.
- **Concurrency safety**: per-entry build lock prevents concurrent
  first-time consumers in parallel mode from each materializing their
  own instance.

### Documentation

- New `## Live Resources` section in CLAUDE.md with API reference, sharing
  mode table, dependency types, capacity, failure semantics, and verbose
  output sample.
- `## Test-Driven Development` section codifies the snapshot-test
  workflow used to develop the framework.
- Design docs in `.ai/plan/live-resources.md` (full design) and
  `.ai/plan/live-resources-example.md` (worked example).

## 0.3.7 (2026-04-23)

### Unified interactive review

- **Single `interact()` function** for both `-i` and `-w` modes, matching
  Python booktest. Previously `-i` mode only had `a/c/q`, now both modes
  support all options: `(a)ccept`, `(c)ontinue`, `(q)uit`, `(v)iew`,
  `(l)ogs`, `(d)iff`, `(aq)` accept & quit.
- **`(a)ccept` hidden on FAIL** tests (matches Python — can't accept a
  test that threw an exception).
- **`runTool()`** for launching external tools, matching Python's
  `run_tool()`. Resolves from `BOOKTEST_{TOOL}` env vars with defaults
  (`diff` for diff_tool, `less` for viewers).

### Bug fixes

- **Always cache return values on OK/DIFF**: Previously .bin files were only
  written when the test passed (snapshot matched) or in auto-accept mode.
  Tests with DIFF status (new or changed snapshots) didn't persist their
  return values, breaking dependent tests. Now matches Python booktest:
  .bin is written whenever the test ran successfully (OK or DIFF), and
  deleted on FAIL (exception/t.fail()).
- **`assertln` fixed to match Python**: No longer throws on failure. Uses
  `iln("ok")` on success (info-only) and `fln("FAILED")` on failure (marks
  failed without throwing). Signature changed from `(label, condition)` to
  `(condition, message)` to match Python.

### Meta tests

- **BinCacheTest**: .bin written on DIFF, deleted on FAIL, dependency
  injection via .bin across runners
- **TokenMarkerTest**: info tokens don't fail, checked tokens cause DIFF,
  tokenizer alignment across feed calls, diff report markers

## 0.3.6 (2026-04-21)

### Tokenizer fix for `t.t("label..").iMsLn { block }` pattern

- **Token alignment fix**: `.` no longer starts a number token in the
  tokenizer. Previously `.40` was tokenized as one number, but when output
  comes from separate `testFeed("..") + infoFeed("40ms")` calls, the `.`
  and `40` are separate tokens. This misalignment caused info-only timing
  diffs to appear as test-failing content diffs.
- **`iMsLn` overload fix**: Removed ambiguous curried `iMsLn(label)(block)`
  overload. When the block returned `String`, Scala silently resolved
  `iMsLn { expr }` to the label overload, discarding timing output entirely.
  Use `t.t("label: ").iMsLn { block }` or `t.i("label: ").iMsLn { block }`
  instead.
- **`TimingInfoTest`**: New test suite verifying that timing differences from
  `iMsLn` are treated as info-only (`.` cyan) and don't cause test failure.

## 0.3.5 (2026-04-18)

### Interactive mode improvements

- **Hard quit (`q`)**: Pressing `q` during interactive mode now stops test
  execution immediately instead of continuing to the next test
- **Accept and quit (`aq`)**: New command to accept the current diff and stop
- **`(d)iff` option**: Launch external diff tool in review mode, configured
  via `BOOKTEST_DIFF_TOOL` env var (defaults to `diff`)
- **Uncolored prompts**: Interactive prompts now render in terminal default
  color, matching Python booktest

### Python-style diff formatting

- **Diff symbols**: `?` (yellow) for content diffs, `!` (red) for fails,
  `.` (cyan) for info-only diffs — matching Python booktest convention
- **Inline diff report**: Generated during test execution with proper
  token-level markers instead of post-hoc line comparison
- **Expected text**: Shown in gray on the right side (`actual | expected`)
- **DIFF status**: Changed from orange to yellow
- **Summary format**: Now separates "differed" and "failed" counts
  (e.g., "2 differed and 1 failed")
- **Final report**: Lists individual failed tests with colored status

### Bug fixes

- **Dependency cache collision**: Fixed parallel execution (`-p4`) crash when
  multiple suites have tests with the same name (e.g., `createData`). Cache
  keys now include suite path.
- **EOF token marking**: Info content beyond snapshot end now correctly marked
  as info (was silently ignored)

### CI

- Added GitHub Actions CI workflow with Scala 3.3.1 tests and 2.12/2.13
  cross-compilation checks

## 0.3.3 (2026-04-07)

- **Orange DIFF status**: DIFF results now shown in orange instead of red,
  distinguishing them from FAIL (red). Matches Python booktest convention.
- **Review mode (`-w`) rewritten**:
  - Shows all results from previous run (names, status, durations)
  - Test selection narrows review (e.g., `examples/TmpDirTest -w`)
  - Trusts case report results instead of re-comparing files
  - Verbose mode (`-v`) shows output content for all tests
  - Interactive mode (`-i`) adds `(v)iew` and `(l)ogs` options
- **SuiteName/testCase args**: Positional arg like `GroceryTest/prefill`
  resolves as suite + test filter
- **Dependency preservation in `-t` filter**: Transitive dependencies of
  matched tests are included so setup tests still run

## 0.3.2 (2026-04-06)

### Breaking changes

- **Snapshot files now include info-line content.** All existing snapshots need
  regeneration (`-S` flag). Previously `iln()` / `i()` output was excluded from
  snapshot files entirely, making them unreadable for data science workflows
  where diagnostic output is essential for review.
- `TestResult` has a new `successState` field (`SuccessState.OK` / `DIFF` / `FAIL`).

### Token-by-token snapshot comparison

Replaces the line-by-line post-hoc comparison with Python booktest's
token-by-token comparison that runs during test execution. Each token is
compared as it is written, enabling precise diff/info/fail markers within a
single output line. Info-only differences (`i()` / `iln()`) no longer cause
test failure, matching Python booktest behavior.

### Anchor/seek for non-linear snapshot matching

Headers (`h1` .. `h5`) now seek to the matching line in the snapshot before
writing, so inserting new sections between existing ones does not cascade false
diffs across the rest of the file. Public API:

- **`t.anchor(prefix)`** / **`t.anchorln(line)`**: Seek then write
- **`t.seekLine(line)`** / **`t.seekPrefix(prefix)`**: Seek only
- **`t.seek(predicate)`**: General-purpose snapshot cursor navigation
- **`t.jump(lineNumber)`**: Absolute positioning

### New methods

- **`t.f(text)`** / **`t.fln(text)`**: Write fail content (always marks test
  as failed, included in snapshot)
- **`t.diff()`**: Mark current line as having a diff
- **`t.fail()`**: Mark current line as failed (no-arg variant)
- **`t.h4(title)`** / **`t.h5(title)`**: Level 4 and 5 headers

### Other changes

- `TestTokenizer`: Tokenizer matching Python booktest rules (whitespace,
  numbers with sign/decimal/scientific notation, alphanumeric words, special
  characters)
- `SuccessState` enum separates snapshot-mismatch from test-logic failure,
  matching Python's two-dimensional result model
- `TestCaseRun` lifecycle: `start()` / `end()` methods for output file and
  snapshot reader management
- `findNextNumber` (used by `peekDouble` / `peekLong`) no longer consumes
  the snapshot token stream

## 0.3.1 (2026-03-13)

- **`--root` CLI flag**: Override package prefix stripping from the command line
  (alternative to setting `root` in `booktest.ini`)
- **Port management API**: `t.acquirePort()`, `t.releasePort()`, `t.withPort { port => }` for
  tests that need network ports
- **Env-configurable port range**: `BOOKTEST_PORT_BASE` and `BOOKTEST_PORT_MAX` environment
  variables for CI environments with restricted ports
- **Suite-level parallel execution**: With `-pN`, suites now run in parallel (tests within
  each suite remain sequential)
- **Fix**: `RelPath` handling for `--output-dir` and `--snapshot-dir` with nested paths

## 0.3.0 (2026-02-14)

Major release adding parallel execution, Python-style file structure, rich test output,
and data science workflow features.

### Parallel Execution

- **`-pN` flag**: Run tests in parallel with N threads (e.g., `-p4`)
- **Resource locks**: Tests sharing mutable state can declare `resourceLocks` to
  serialize execution even under `-pN`
- Dependency-aware scheduling ensures prerequisites complete before dependents run

### Continue Mode

- **`-c` / `--continue` flag**: Skip tests that passed in the previous run,
  re-running only failures
- Test results persisted in `cases.ndjson` (Python-compatible format)

### Python-Style File Structure

Snapshot files reorganized to match the Python booktest layout:

```
books/
├── .out/                        # Test execution output (gitignored)
│   └── SuiteName/
│       ├── testName/            # Tmp directory
│       ├── testName.md          # Test output
│       ├── testName.log         # Captured stdout/stderr
│       └── testName.bin         # Return value cache
├── SuiteName/                   # Committed snapshots
│   └── testName.md
```

### Configuration File (`booktest.ini`)

- Define test root package, default groups, and exclude patterns
- Named groups for running sets of tests (e.g., `./do test examples`)
- Exclude patterns to skip specific tests by default

### Metrics with Tolerance

- **`t.tmetric(name, value, tolerance)`**: Track numeric metrics with absolute tolerance
- **`t.tmetricPct(name, value, tolerancePct)`**: Percentage-based tolerance
- **Direction constraints**: `direction = Some("min")` prevents regressions (value must
  not decrease), `direction = Some("max")` prevents increases
- When value is within tolerance of the snapshot, the old value is kept for stable diffs

### Image Support

- **`t.timage(file, caption)`**: Include images in tested snapshot output
- **`t.iimage(file, caption)`**: Include images as info-only output
- **`t.renameFileToHash(filename)`**: Rename files to content hash for deterministic names
- Images stored in per-test asset directories

### Table Output

- **`t.ttable(headers, rows)`**: Markdown table in tested output
- **`t.itable(map)`**: Info-only table from key-value Map
- **`t.ttable(caseClasses)`**: Auto-generate table from case class sequence using reflection

### Snapshot Caching

- **`t.snapshot(name) { expensive() }`**: Cache expensive computations
- Automatic invalidation when arguments change (hash-based)
- **`-S` flag** forces recomputation of all cached snapshots
- Methods: `hasSnapshot()`, `invalidateSnapshot()`, `invalidateAllSnapshots()`

### Temporary Directories

- **`t.tmpDir(subpath)`**, **`t.tmpFile(subpath)`**, **`t.tmpPath(subpath)`**:
  Create temp files/directories that persist between dependent tests
- Automatically cleared on test re-run

### Async Support

- **`t.await(future)`**: Wait for a Future with configurable timeout
- **`t.async { implicit ec => ... }`**: Run async blocks with automatic ExecutionContext
- **`t.ec`**: Access the test's implicit ExecutionContext

### Test Markers

- **`mark(testName, markers...)`**: Tag tests with categories
- Predefined: `Slow`, `Fast`, `Integration`, `Unit`, `GPU`, `Network`, `Flaky`
- Query with `getMarkers()`, `hasMarker()`

### Setup/Teardown Hooks

- **`setup(t)`** / **`teardown(t)`**: Run before/after each test
- **`beforeAll()`** / **`afterAll()`**: Run once per suite
- `teardown` always executes, even on test failure

### Log Capture

- Stdout/stderr captured to `.log` files during test execution
- Captured output available in review mode

### Additional CLI Options

- **`--garbage`**: List orphan files in `books/` not corresponding to active tests
- **`--clean`**: Remove orphan files and temp directories
- **`--tree`**: Hierarchical tree display with `-l`
- **`--inline`**: Show diffs inline during execution
- **`-S` / `--recapture`**: Force regenerate all snapshots
- **`-s` / `--update`**: Auto-accept all snapshot changes

### Other Improvements

- **`t.assertln(condition, message)`**: Assert with automatic OK/FAILED output
- **`t.key(key, value)`**: Output labeled key-value pairs
- **`t.fail(message)`**: Explicitly mark test as failed
- **`t.iMsLn("label") { block }`**: Execute block and print elapsed time as info
- **`t.ms { block }`**: Returns `(elapsed_ms, result)` tuple
- **`t.tln` / `t.iln` without parentheses**: Output empty line without needing `()`
- **Safer test discovery**: Helper methods starting with `test` that take extra
  parameters (beyond `TestCaseRun`) are no longer picked up as phantom tests
  unless they have a `@DependsOn` annotation
- Python-style colored terminal output
- SBT plugin scaffolding (`plugin/` directory)

## 0.2.1 (2026-02-07)

- Fix publishing to include all Scala versions (2.12, 2.13, 3.3)
- `./do publish` now uses `+publishSigned` for cross-compilation

## 0.2.0 (2026-02-06)

- `t.fail()`, `t.file()`, `t.iMsLn()` methods
- `t.ms{}`, `t.iUsPerOpLn()`, `t.tUsPerOpLn()` for performance testing
- `t.tLongLn()`, `t.tDoubleLn()` with tolerance parameter
- `t.assertln()` for assertions
- `t.peekDouble`, `t.peekLong`, `t.peekToken` for snapshot comparison
- Cross-compilation: Scala 2.12.18, 2.13.12, 3.3.1
- Info lines correctly excluded from snapshot comparison