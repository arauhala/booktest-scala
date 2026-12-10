package booktest.test

import booktest._

/** Helper suite for LeafTmpCleanupTest. Every case writes a scratch file into its
  * own `.tmp`; they differ in how they end and in who depends on them. */
class LeafTmpCases extends TestSuite {
  private def scratch(t: TestCaseRun): os.Path = {
    val f = t.tmpDir("work") / "scratch.txt"
    os.write.over(f, "scratch")
    f
  }

  /** Passes, and nothing depends on it: its .tmp is dropped. */
  def testLeafOk(t: TestCaseRun): Unit = {
    scratch(t)
    t.tln("a passing leaf")
  }

  /** Fails: its .tmp is kept for inspection. */
  def testLeafFail(t: TestCaseRun): Unit = {
    scratch(t)
    t.tln("a failing leaf")
    t.fail("intentional failure")
  }

  /** Its output changes every run, so the second run is a DIFF: kept. */
  def testLeafDiff(t: TestCaseRun): Unit = {
    scratch(t)
    t.tln(s"changes every run: ${System.nanoTime()}")
  }

  /** A producer: returns a path into its own .tmp. Kept, because a consumer
    * reads it, possibly in a later run where this case is not re-run. */
  def testProducer(t: TestCaseRun): String = {
    t.tln("producing a state dir")
    scratch(t).toString
  }

  @DependsOn(Array("testProducer"))
  def testConsumer(t: TestCaseRun, path: String): Unit = {
    t.tln(s"producer's file readable: ${os.exists(os.Path(path))}")
    if (!os.exists(os.Path(path))) t.fail(s"producer's .tmp is gone: $path")
  }
}

/** Helper suite: a live resource built from a case's value. That case has no
  * dependent CASE, only a dependent resource, and must keep its .tmp too. */
class LeafTmpResourceCases extends TestSuite {
  val base: TestRef[String] = test("resourceBase") { t =>
    t.tln("producing a resource's input")
    val f = t.tmpDir("work") / "scratch.txt"
    os.write.over(f, "scratch")
    f.toString
  }
  val held = liveResource("held", base) { (p: String) =>
    new AutoCloseable { val path: String = p; def close(): Unit = () }
  }
}

/** Helper suite: a passing leaf whose `.tmp` cannot be removed (a read-only
  * subdirectory holds a file, as a lingering writer or open engine might), and a
  * second case that must still run after it. */
class LeafTmpUndeletableCases extends TestSuite {
  def testStuck(t: TestCaseRun): Unit = {
    val locked = t.tmpDir("locked")
    os.write.over(locked / "held.txt", "held")
    os.perms.set(locked, "r-xr-xr-x")
    t.tln("a passing leaf whose .tmp cannot be removed")
  }
  def testAfter(t: TestCaseRun): Unit = t.tln("runs after the stuck case")
}

/** Meta test: a case's `<case>.tmp/` is removed as soon as it finishes, but only
  * when it passed OK and nothing can read it later; `keepTmp` keeps everything.
  * Gates kept every case's `.tmp` (whole databases) to the end of the run. */
class LeafTmpCleanupTest extends TestSuite {

  private def config(dir: os.Path, accept: Boolean, keepTmp: Boolean = false): RunConfig = {
    val log = new java.io.PrintStream(new java.io.FileOutputStream((dir / "runner.log").toIO, true))
    RunConfig(outputDir = dir, snapshotDir = dir, verbose = false,
      updateSnapshots = accept, output = log, keepTmp = keepTmp)
  }

  private def tmpOf(dir: os.Path, suite: String, test: String): os.Path =
    dir / ".out" / "booktest" / "test" / suite / s"$test.tmp"

  private def check(t: TestCaseRun, claim: String, ok: Boolean): Unit = {
    t.tln(s"[${if (ok) "OK" else "FAIL"}] $claim")
    if (!ok) t.fail(claim)
  }

  /** Two runs: the first accepts the snapshots, the second is the one checked,
    * so a stable case is OK there, not a new snapshot. */
  private def twoRuns(dir: os.Path, keepTmp: Boolean): Map[String, SuccessState] = {
    new TestRunner(config(dir, accept = true, keepTmp)).runSuite(new LeafTmpCases())
    val r = new TestRunner(config(dir, accept = false, keepTmp)).runSuite(new LeafTmpCases())
    r.results.map(x => x.testName.split("/").last -> x.successState).toMap
  }

  def testOnlyAPassingLeafLosesItsTmp(t: TestCaseRun): Unit = {
    t.h1("A passing leaf's .tmp is removed; the rest are kept")
    t.tln("Each case writes `work/scratch.txt` into its `.tmp`. After the second run:")
    t.tln("a passing case nothing depends on has no `.tmp`; a FAIL, a DIFF and a producer")
    t.tln("whose consumer reads its file keep theirs.")
    t.tln()
    val dir = t.tmpDir("default")
    val states = twoRuns(dir, keepTmp = false)
    def has(c: String) = os.exists(tmpOf(dir, "LeafTmpCases", c))
    t.ttable(Seq("case", "state", ".tmp kept"),
      Seq("leafOk", "leafFail", "leafDiff", "producer", "consumer").map(c =>
        Seq[Any](c, states.get(c).map(_.toString).getOrElse("-"), has(c))))
    t.tln()
    check(t, "premise: leafOk passed OK", states.get("leafOk").contains(SuccessState.OK))
    check(t, "premise: leafFail failed", states.get("leafFail").contains(SuccessState.FAIL))
    check(t, "premise: leafDiff differed", states.get("leafDiff").contains(SuccessState.DIFF))
    check(t, "the passing leaf's .tmp is gone", !has("leafOk"))
    check(t, "the failing case keeps its .tmp", has("leafFail"))
    check(t, "the differing case keeps its .tmp", has("leafDiff"))
    check(t, "the producer keeps its .tmp", has("producer"))
    check(t, "the consumer passed, reading the producer's file", states.get("consumer").contains(SuccessState.OK))
    check(t, "the consumer, itself a passing leaf, loses its .tmp", !has("consumer"))
  }

  def testKeepTmpKeepsEverything(t: TestCaseRun): Unit = {
    t.h1("keepTmp keeps every .tmp")
    val dir = t.tmpDir("keep")
    val states = twoRuns(dir, keepTmp = true)
    // the consumer writes no .tmp of its own; the other four each write one
    val writers = Seq("leafOk", "leafFail", "leafDiff", "producer")
    val kept = writers.filter(c => os.exists(tmpOf(dir, "LeafTmpCases", c)))
    t.tln(s"kept: ${kept.mkString(", ")}")
    check(t, "premise: leafOk passed OK", states.get("leafOk").contains(SuccessState.OK))
    check(t, "with keepTmp, the passing leaf keeps its .tmp", kept.contains("leafOk"))
    check(t, "with keepTmp, all four cases that wrote a .tmp keep it", kept == writers)
  }

  def testAConsumerAloneStillReadsItsProducer(t: TestCaseRun): Unit = {
    t.h1("A later run of the consumer alone still finds the producer's files")
    t.tln("The producer is not re-run (its value is loaded from `.bin`), so the consumer")
    t.tln("reads a path into the producer's `.tmp` from an earlier run. That is why a")
    t.tln("producer must keep its `.tmp` even when it passed.")
    t.tln()
    val dir = t.tmpDir("later")
    twoRuns(dir, keepTmp = false)
    val only = new TestRunner(config(dir, accept = false).copy(testFilter = Some("consumer")))
      .runSuite(new LeafTmpCases())
    val c = only.results.find(_.testName.endsWith("consumer")).map(_.successState)
    t.tln(s"consumer alone: ${c.getOrElse("not run")}")
    check(t, "the consumer run alone passes", c.contains(SuccessState.OK))
  }

  def testALiveResourcesInputKeepsItsTmp(t: TestCaseRun): Unit = {
    t.h1("A case a live resource is built from keeps its .tmp")
    val dir = t.tmpDir("resource")
    new TestRunner(config(dir, accept = true)).runSuite(new LeafTmpResourceCases())
    val r = new TestRunner(config(dir, accept = false)).runSuite(new LeafTmpResourceCases())
    val st = r.results.find(_.testName.endsWith("resourceBase")).map(_.successState)
    val kept = os.exists(tmpOf(dir, "LeafTmpResourceCases", "resourceBase"))
    t.tln(s"resourceBase: ${st.getOrElse("-")}, .tmp kept: $kept")
    check(t, "premise: resourceBase passed OK", st.contains(SuccessState.OK))
    check(t, "a case a live resource depends on keeps its .tmp", kept)
  }

  def testACleanupFailureDoesNotFailTheCase(t: TestCaseRun): Unit = {
    t.h1("A .tmp that cannot be removed leaves the case OK and the run going")
    t.tln("Cleanup is housekeeping: if removing the `.tmp` throws, the case keeps its")
    t.tln("verdict and the next case still runs. The undeletable `.tmp` is just kept.")
    t.tln()
    val dir = t.tmpDir("stuck")
    val locked = tmpOf(dir, "LeafTmpUndeletableCases", "stuck") / "locked"
    def unlock(): Unit = if (os.exists(locked)) os.perms.set(locked, "rwxr-xr-x")
    try {
      new TestRunner(config(dir, accept = true)).runSuite(new LeafTmpUndeletableCases())
      unlock()
      val r = new TestRunner(config(dir, accept = false)).runSuite(new LeafTmpUndeletableCases())
      val st = r.results.map(x => x.testName.split("/").last -> x.successState).toMap
      t.tln(s"stuck: ${st.getOrElse("stuck", "-")}, after: ${st.getOrElse("after", "not run")}")
      check(t, "premise: the .tmp really could not be removed", os.exists(locked))
      check(t, "the case whose cleanup failed is still OK", st.get("stuck").contains(SuccessState.OK))
      check(t, "the next case still ran and passed", st.get("after").contains(SuccessState.OK))
    } finally unlock()
  }
}
