package booktest.test

import booktest._

/** Helper suite for DiskBudgetTest. Each case leaves a marker file, so the test
  * can tell whether it ran at all. */
class DiskBudgetCases extends TestSuite {
  private def mark(t: TestCaseRun): Unit = os.write.over(t.testOutDir / os.up / s"${t.testName}.ran", "ran")
  def testFirst(t: TestCaseRun): Unit = { mark(t); t.tln("first") }
  def testSecond(t: TestCaseRun): Unit = { mark(t); t.tln("second") }
}

/** Helper suite: a live resource with two consumers, then a case that looks at
  * whether the resource was closed. `DiskProbes.refuseNext` lets the first
  * consumer make the floor refuse the second. */
class DiskBudgetResourceCases extends TestSuite {
  @volatile var closed = false
  val res: ResourceRef[AutoCloseable] = liveResource("res") {
    new AutoCloseable { def close(): Unit = closed = true }
  }
  test("consumerA", res) { (t: TestCaseRun, _: AutoCloseable) =>
    DiskProbes.refuseNext.set(1)
    t.tln("a")
  }
  test("consumerB", res) { (t: TestCaseRun, _: AutoCloseable) => t.tln("b") }
  test("observer") { (t: TestCaseRun) => t.tln(s"closed before the end of the run: $closed") }
}

/** Helper suite: a consumer whose producer must be auto-run. */
class DiskBudgetDepCases extends TestSuite {
  def testProducer(t: TestCaseRun): String = { t.tln("p"); "value" }
  @DependsOn(Array("testProducer"))
  def testConsumer(t: TestCaseRun, v: String): Unit = t.tln(s"got $v")
}

/** Test-only disk probes. */
object DiskProbes {
  val plenty: os.Path => (Long, Long) = _ => (1L << 40, 1L << 41)
  val full: os.Path => (Long, Long) = _ => (0L, 1L << 41)
  /** Plenty, except that the next `refuseNext` checks see a full disk. */
  val refuseNext = new java.util.concurrent.atomic.AtomicInteger(0)
  val scripted: os.Path => (Long, Long) = p =>
    if (refuseNext.getAndUpdate(n => math.max(0, n - 1)) > 0) full(p) else plenty(p)
  val broken: os.Path => (Long, Long) = _ => throw new java.io.IOException("no such file store")
}

/** Meta test: with a free-space floor (`--min-free`), a case does not start on
  * a disk below it. It fails at once with a "disk budget" message naming the
  * free space and the floor, instead of filling the disk halfway through and
  * taking the next job down with it. */
class DiskBudgetTest extends TestSuite {

  private def run(t: TestCaseRun, name: String, floor: Option[String], threads: Int = 1): (os.Path, RunResult) = {
    val dir = t.tmpDir(name)
    val log = new java.io.PrintStream(new java.io.FileOutputStream((dir / "runner.log").toIO, true))
    val cfg = RunConfig(outputDir = dir, snapshotDir = dir, verbose = false, updateSnapshots = true,
      output = log, threads = threads, minFree = floor.map(DiskFloor.parse))
    (dir, new TestRunner(cfg).runMultipleSuites(List(new DiskBudgetCases())))
  }

  private def ran(dir: os.Path, c: String): Boolean =
    os.exists(dir / ".out" / "booktest" / "test" / "DiskBudgetCases" / s"$c.ran")

  private def check(t: TestCaseRun, claim: String, ok: Boolean): Unit = {
    t.tln(s"[${if (ok) "OK" else "FAIL"}] $claim")
    if (!ok) t.fail(claim)
  }

  def testFloorSpellings(t: TestCaseRun): Unit = {
    t.h1("A floor is a size or a share of the disk")
    t.ttable(Seq("spelling", "means"),
      Seq("10G", "512M", "2048K", "1T", "1073741824", "5%").map(s => Seq[Any](s, DiskFloor.parse(s).toString)))
    t.tln()
    Seq("", "ten", "-1G", "120%", "5X", "99999999999T").foreach { bad =>
      val rejected = try { DiskFloor.parse(bad); false } catch { case _: IllegalArgumentException => true }
      check(t, s"'$bad' is rejected", rejected)
    }
  }

  def testAboveTheFloorRunsAsUsual(t: TestCaseRun): Unit = {
    t.h1("Above the floor, every case runs")
    val (dir, r) = run(t, "above", Some("1K"))
    t.tln(s"run succeeded: ${r.success}")
    check(t, "both cases ran", ran(dir, "first") && ran(dir, "second"))
    check(t, "the run succeeded", r.success)
  }

  def testBelowTheFloorNoCaseStarts(t: TestCaseRun): Unit = {
    t.h1("Below the floor, no case starts and each fails with a disk budget message")
    val (dir, r) = run(t, "below", Some("100000T"))
    r.results.sortBy(_.testName).foreach(x => t.tln(s"${x.testName.split("/").last}: ${x.successState}"))
    val msg = r.results.headOption.flatMap(_.diff).getOrElse("")
    check(t, "neither case ran", !ran(dir, "first") && !ran(dir, "second"))
    check(t, "every case FAILs", r.results.nonEmpty && r.results.forall(_.successState == SuccessState.FAIL))
    check(t, "the message says disk budget", msg.contains("disk budget"))
    check(t, "the message names the floor and the free space", msg.contains("100000T") && msg.contains("free"))
  }

  def testBelowTheFloorUnderParallelRuns(t: TestCaseRun): Unit = {
    t.h1("-p2: the same")
    val (dir, r) = run(t, "below-p2", Some("100000T"), threads = 2)
    check(t, "neither case ran", !ran(dir, "first") && !ran(dir, "second"))
    check(t, "every case FAILs", r.results.nonEmpty && r.results.forall(_.successState == SuccessState.FAIL))
  }

  private def cfg(dir: os.Path, floor: String, probe: os.Path => (Long, Long)): RunConfig = {
    val log = new java.io.PrintStream(new java.io.FileOutputStream((dir / "runner.log").toIO, true))
    RunConfig(outputDir = dir, snapshotDir = dir, verbose = false, updateSnapshots = true,
      output = log, minFree = Some(DiskFloor.parse(floor)), diskProbe = probe)
  }

  /** Accept the snapshots, then a cached run on a roomy disk: a cache entry is
    * recorded only for a case that passed against an existing snapshot. */
  private def cached(dir: os.Path): Unit = {
    new TestRunner(cfg(dir, "1G", DiskProbes.plenty)).runMultipleSuites(List(new DiskBudgetCases()))
    val r = new TestRunner(cfg(dir, "1G", DiskProbes.plenty).copy(updateSnapshots = false, useCache = true))
      .runMultipleSuites(List(new DiskBudgetCases()))
    require(r.success, "premise: the cached run passed")
  }

  def testACacheHitIsNeverRefused(t: TestCaseRun): Unit = {
    t.h1("A result-cache hit writes nothing, so a full disk does not refuse it")
    val dir = t.tmpDir("cache-hit")
    cached(dir)
    val r = new TestRunner(cfg(dir, "1G", DiskProbes.full).copy(useCache = true)).runMultipleSuites(List(new DiskBudgetCases()))
    r.results.sortBy(_.testName).foreach(x => t.tln(s"${x.testName.split("/").last}: ${x.successState}"))
    check(t, "every cached case is OK on a full disk", r.results.nonEmpty && r.results.forall(_.successState == SuccessState.OK))
  }

  def testVerifyCacheBelowTheFloorBlamesNoKey(t: TestCaseRun): Unit = {
    t.h1("--verify-cache on a full disk: refused cases are not stale cache entries")
    t.tln("A case the floor refused did not run, so it says nothing about its cache")
    t.tln("entry: the entry stays, and no key is blamed.")
    t.tln()
    val dir = t.tmpDir("verify")
    cached(dir)
    val v = new TestRunner(cfg(dir, "1G", DiskProbes.full).copy(verifyCache = true)).runMultipleSuites(List(new DiskBudgetCases()))
    val blamed = v.results.exists(_.diff.exists(_.contains("STALE CACHE ENTRY")))
    val after = new TestRunner(cfg(dir, "1G", DiskProbes.plenty).copy(requireCache = true)).runMultipleSuites(List(new DiskBudgetCases()))
    check(t, "the refused cases FAIL with the disk budget reason",
      v.results.nonEmpty && v.results.forall(_.diff.exists(_.contains("disk budget"))))
    check(t, "no cache key is blamed", !blamed)
    check(t, "the cache entries survive (a later --require-cache run passes)", after.success)
  }

  def testARefusedConsumerReleasesItsLiveResource(t: TestCaseRun): Unit = {
    t.h1("A refused consumer releases its reservation on a live resource")
    t.tln("Otherwise the resource stays open until the end of the run, holding its")
    t.tln("ports, memory and disk.")
    t.tln()
    val dir = t.tmpDir("resource")
    DiskProbes.refuseNext.set(0)
    val suite = new DiskBudgetResourceCases()
    val r = new TestRunner(cfg(dir, "1G", DiskProbes.scripted)).runMultipleSuites(List(suite))
    r.results.sortBy(_.testName).foreach(x => t.tln(s"${x.testName.split("/").last}: ${x.successState}"))
    val obs = os.read(dir / ".out" / "booktest" / "test" / "DiskBudgetResourceCases" / "observer.md")
    check(t, "consumerB was refused", r.results.exists(x => x.testName.endsWith("/consumerB") && x.successState == SuccessState.FAIL))
    check(t, "the resource was closed when its last consumer was done", obs.contains("closed before the end of the run: true"))
  }

  def testARefusedDependencyNamesTheDiskBudget(t: TestCaseRun): Unit = {
    t.h1("A dependency auto-run that the floor refuses says why")
    t.tln("The producer's stored value is there when the run is planned, so only the")
    t.tln("consumer is scheduled; it is gone when the consumer starts, so the consumer")
    t.tln("auto-runs the producer, and the floor refuses that auto-run.")
    t.tln()
    val dir = t.tmpDir("dep")
    new TestRunner(cfg(dir, "1G", DiskProbes.plenty)).runMultipleSuites(List(new DiskBudgetDepCases()))
    val bin = dir / ".out" / "booktest" / "test" / "DiskBudgetDepCases" / "producer.bin"
    check(t, "premise: the producer's value was stored", os.exists(bin))
    // Checks, in order: the run banner, the consumer, the producer's auto-run.
    val calls = new java.util.concurrent.atomic.AtomicInteger(0)
    val probe: os.Path => (Long, Long) = p => calls.incrementAndGet() match {
      case 1 => DiskProbes.plenty(p)
      case 2 => os.remove(bin); DiskProbes.plenty(p)
      case _ => DiskProbes.full(p)
    }
    val r = new TestRunner(cfg(dir, "1G", probe).copy(testFilter = Some("consumer")))
      .runMultipleSuites(List(new DiskBudgetDepCases()))
    t.tln(s"disk checks: ${calls.get}")
    val c = r.results.find(_.testName.endsWith("/consumer"))
    t.tln(s"consumer: ${c.map(_.successState).getOrElse("-")}")
    check(t, "the consumer FAILs", c.exists(_.successState == SuccessState.FAIL))
    // The diff report cuts lines at 60 characters; the case's output has the whole reason.
    check(t, "its output gives the disk budget reason", c.exists(_.output.contains("disk budget")))
  }

  def testAnUninspectableDiskWarnsOnceAndRuns(t: TestCaseRun): Unit = {
    t.h1("A disk that cannot be inspected: warn once, run every case")
    val dir = t.tmpDir("broken")
    val bytes = new java.io.ByteArrayOutputStream()
    val ps = new java.io.PrintStream(bytes, true, "UTF-8")
    val r = new TestRunner(cfg(dir, "1G", DiskProbes.broken).copy(output = ps)).runMultipleSuites(List(new DiskBudgetCases()))
    val warnings = fansi.Str(bytes.toString("UTF-8")).plainText.linesIterator.count(_.contains("could not check free space"))
    t.tln(s"warnings printed: $warnings")
    check(t, "both cases ran", ran(dir, "first") && ran(dir, "second"))
    check(t, "the run succeeded", r.success)
    check(t, "the warning is printed exactly once", warnings == 1)
  }

  def testNoFloorByDefault(t: TestCaseRun): Unit = {
    t.h1("Without a floor nothing is checked")
    val (dir, r) = run(t, "none", None)
    check(t, "both cases ran", ran(dir, "first") && ran(dir, "second"))
    check(t, "the run succeeded", r.success)
  }
}
