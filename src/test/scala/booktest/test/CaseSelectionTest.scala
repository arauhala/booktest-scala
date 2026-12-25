package booktest.test

import booktest._

/** Helper suite for CaseSelectionTest: each case counts its runs. */
class CaseSelectCases extends TestSuite {
  def testFirst(t: TestCaseRun): Unit = { CaseSelectCases.ran("first"); t.tln("first") }
  def testSecond(t: TestCaseRun): Unit = { CaseSelectCases.ran("second"); t.tln("second") }
  def testThird(t: TestCaseRun): Unit = { CaseSelectCases.ran("third"); t.tln("third") }
}

object CaseSelectCases {
  private val counts = new java.util.concurrent.ConcurrentHashMap[String, Integer]()
  def ran(name: String): Unit = counts.merge(name, 1, (a: Integer, b: Integer) => a + b)
  def reset(): Unit = counts.clear()
  def count(name: String): Int = Option(counts.get(name)).map(_.intValue).getOrElse(0)
}

/** Meta test: case paths given on the command line select per suite. Two case paths of ONE suite used to share a
  * single filter: the last overwrote the first, and the suite was listed once per path, so the last case ran twice
  * and the first never (seen in a downstream gate, 25.12). Each case below runs through `BooktestMain.main`. */
class CaseSelectionTest extends TestSuite {
  override protected def resourceLocks: List[String] = List("case-select-cases")

  private def run(t: TestCaseRun, name: String, paths: String*): Unit = {
    val dir = t.tmpDir(name)
    CaseSelectCases.reset()
    val rel = dir.relativeTo(os.pwd).toString // main takes paths relative to the working directory
    BooktestMain.main(Array("-s", "--output-dir", rel, "--snapshot-dir", rel,
      "--root", "booktest.test") ++ paths)
    t.tln(s"arguments: ${paths.mkString(" ")}")
    t.ttable(Seq("case", "runs"), Seq("first", "second", "third").map(c => Seq[Any](c, CaseSelectCases.count(c))))
    t.tln()
  }

  private def check(t: TestCaseRun, claim: String, ok: Boolean): Unit = {
    t.tln(s"[${if (ok) "OK" else "FAIL"}] $claim")
    if (!ok) t.fail(claim)
  }

  private def runs = Seq("first", "second", "third").map(CaseSelectCases.count)

  def testTwoCasePathsOfOneSuiteRunEachOnce(t: TestCaseRun): Unit = {
    t.h1("Two case paths of one suite: each runs once")
    run(t, "two", "CaseSelectCases/first", "CaseSelectCases/second")
    check(t, "first ran once, second ran once, third did not run", runs == Seq(1, 1, 0))
  }

  def testOneCasePathStillSelectsOnlyThatCase(t: TestCaseRun): Unit = {
    t.h1("One case path: only that case runs (unchanged)")
    run(t, "one", "CaseSelectCases/second")
    check(t, "only second ran, once", runs == Seq(0, 1, 0))
  }

  def testACasePathAndItsSuiteRunTheWholeSuiteOnce(t: TestCaseRun): Unit = {
    t.h1("A case path and its whole suite: the whole suite, once")
    run(t, "both", "CaseSelectCases/first", "CaseSelectCases")
    check(t, "every case ran exactly once", runs == Seq(1, 1, 1))
  }

  def testTheSameCasePathTwiceRunsItOnce(t: TestCaseRun): Unit = {
    t.h1("The same case path twice: once")
    run(t, "same", "CaseSelectCases/third", "CaseSelectCases/third")
    check(t, "third ran once", runs == Seq(0, 0, 1))
  }
}
