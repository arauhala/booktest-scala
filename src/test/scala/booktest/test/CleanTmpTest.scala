package booktest.test

import booktest._

/** Helper suite for CleanTmpTest. Every case writes into its own `.tmp` and
  * prints to stdout (so it has a log). */
class CleanTmpCases extends TestSuite {
  private def state(t: TestCaseRun): os.Path = {
    val f = t.tmpDir("state") / "data.txt"
    os.write.over(f, "state")
    System.out.println(s"${t.testName} wrote its state")
    f
  }

  def testProducer(t: TestCaseRun): String = { t.tln("producing"); state(t).toString }

  @DependsOn(Array("testProducer"))
  def testConsumer(t: TestCaseRun, path: String): Unit = {
    System.out.println("consumer reading")
    t.tln(s"producer's state readable: ${os.exists(os.Path(path))}")
  }

  def testBadProducer(t: TestCaseRun): String = { t.tln("producing"); state(t).toString }

  /** Fails when `CleanTmpCases.failBad` is set: its producer's state is then
    * evidence, and must be kept. */
  @DependsOn(Array("testBadProducer"))
  def testBadConsumer(t: TestCaseRun, path: String): Unit = {
    System.out.println("bad consumer reading")
    t.tln(s"producer's state readable: ${os.exists(os.Path(path))}")
    if (CleanTmpCases.failBad) t.fail("intentional failure")
  }

  def testLeaf(t: TestCaseRun): Unit = { state(t); t.tln("a passing leaf") }

  val resInput: TestRef[String] = test("resInput") { t => t.tln("resource input"); state(t).toString }
  val res: ResourceRef[AutoCloseable] = liveResource("res", resInput) { (p: String) =>
    new AutoCloseable { val path: String = p; def close(): Unit = () }
  }
  test("resConsumer", res) { (t: TestCaseRun, _: AutoCloseable) => t.tln("used the resource") }
}

object CleanTmpCases { @volatile var failBad = false }

/** Meta test: `cleanTmp` (`--clean-tmp`, `BOOKTEST_CLEAN_TMP=1`) is for small
  * disks. On top of the default (a passing case nothing depends on drops its
  * `.tmp`), at the end of the run it removes the `.tmp` and the stored value
  * (`.bin`) of every producer that passed and whose dependents all passed, and
  * the log of every passing case. A later run that needs a removed producer's
  * value re-runs it. Failures keep everything, for diagnosis. */
class CleanTmpTest extends TestSuite {
  override protected def resourceLocks: List[String] = List("clean-tmp-cases")

  private def config(dir: os.Path, accept: Boolean, clean: Boolean): RunConfig = {
    val log = new java.io.PrintStream(new java.io.FileOutputStream((dir / "runner.log").toIO, true))
    RunConfig(outputDir = dir, snapshotDir = dir, verbose = false, updateSnapshots = accept,
      output = log, cleanTmp = clean)
  }

  private def out(dir: os.Path, file: String): os.Path =
    dir / ".out" / "booktest" / "test" / "CleanTmpCases" / file

  private def check(t: TestCaseRun, claim: String, ok: Boolean): Unit = {
    t.tln(s"[${if (ok) "OK" else "FAIL"}] $claim")
    if (!ok) t.fail(claim)
  }

  /** Accept the snapshots, then the run that is checked. */
  private def twoRuns(dir: os.Path, clean: Boolean): Map[String, SuccessState] = {
    CleanTmpCases.failBad = false
    new TestRunner(config(dir, accept = true, clean = false)).runMultipleSuites(List(new CleanTmpCases()))
    CleanTmpCases.failBad = true
    try {
      val r = new TestRunner(config(dir, accept = false, clean)).runMultipleSuites(List(new CleanTmpCases()))
      r.results.map(x => x.testName.split("/").last -> x.successState).toMap
    } finally CleanTmpCases.failBad = false
  }

  private def table(t: TestCaseRun, dir: os.Path, states: Map[String, SuccessState]): Unit = {
    def has(f: String) = os.exists(out(dir, f))
    t.ttable(Seq("case", "state", ".tmp", ".bin", ".log"),
      Seq("producer", "consumer", "badProducer", "badConsumer", "leaf", "resInput", "resConsumer").map(c =>
        Seq[Any](c, states.get(c).map(_.toString).getOrElse("-"), has(s"$c.tmp"), has(s"$c.bin"), has(s"$c.log"))))
    t.tln()
  }

  def testCleanTmpRemovesWhatNoLongerMatters(t: TestCaseRun): Unit = {
    t.h1("--clean-tmp: what is left after a run")
    val dir = t.tmpDir("clean")
    val states = twoRuns(dir, clean = true)
    table(t, dir, states)
    def has(f: String) = os.exists(out(dir, f))
    check(t, "premise: the consumer passed, reading its producer's state", states.get("consumer").contains(SuccessState.OK))
    check(t, "premise: the bad consumer failed", states.get("badConsumer").contains(SuccessState.FAIL))
    check(t, "the producer's .tmp is gone", !has("producer.tmp"))
    check(t, "the producer's .bin is gone, so a later run re-runs it", !has("producer.bin"))
    check(t, "the passing leaf's log is gone", !has("leaf.log"))
    check(t, "the passing consumer's log is gone", !has("consumer.log"))
    check(t, "a live resource's input is gone once the resource is closed", !has("resInput.tmp"))
    check(t, "the failing consumer keeps its log", has("badConsumer.log"))
    check(t, "the failing consumer's producer keeps its .tmp", has("badProducer.tmp"))
    check(t, "the failing consumer's producer keeps its .bin", has("badProducer.bin"))
  }

  def testALaterRunReRunsARemovedProducer(t: TestCaseRun): Unit = {
    t.h1("A later run of the consumer alone re-runs its removed producer")
    val dir = t.tmpDir("later")
    twoRuns(dir, clean = true)
    val r = new TestRunner(config(dir, accept = false, clean = false).copy(testFilter = Some("consumer")))
      .runMultipleSuites(List(new CleanTmpCases()))
    val c = r.results.find(_.testName.endsWith("/consumer")).map(_.successState)
    t.tln(s"consumer alone: ${c.getOrElse("not run")}")
    check(t, "the consumer passes", c.contains(SuccessState.OK))
    check(t, "the producer ran again", r.results.exists(_.testName.endsWith("/producer")))
  }

  def testWithoutTheFlagNothingChanges(t: TestCaseRun): Unit = {
    t.h1("Without --clean-tmp: producers and logs are kept, as before")
    val dir = t.tmpDir("default")
    val states = twoRuns(dir, clean = false)
    table(t, dir, states)
    def has(f: String) = os.exists(out(dir, f))
    check(t, "the producer keeps its .tmp", has("producer.tmp"))
    check(t, "the producer keeps its .bin", has("producer.bin"))
    check(t, "the passing leaf keeps its log", has("leaf.log"))
    check(t, "the passing leaf's .tmp is gone (the default since 0.4.16)", !has("leaf.tmp"))
  }
}
