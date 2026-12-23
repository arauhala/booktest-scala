package booktest.test

import booktest._

/** Helper suite for DiskBudgetTest. Each case leaves a marker file, so the test
  * can tell whether it ran at all. */
class DiskBudgetCases extends TestSuite {
  private def mark(t: TestCaseRun): Unit = os.write.over(t.testOutDir / os.up / s"${t.testName}.ran", "ran")
  def testFirst(t: TestCaseRun): Unit = { mark(t); t.tln("first") }
  def testSecond(t: TestCaseRun): Unit = { mark(t); t.tln("second") }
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
    Seq("", "ten", "-1G", "120%", "5X").foreach { bad =>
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

  def testNoFloorByDefault(t: TestCaseRun): Unit = {
    t.h1("Without a floor nothing is checked")
    val (dir, r) = run(t, "none", None)
    check(t, "both cases ran", ran(dir, "first") && ran(dir, "second"))
    check(t, "the run succeeded", r.success)
  }
}
