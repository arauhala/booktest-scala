package booktest.test

import booktest._

/** Helper suite for WarningsTest. `slow` is a run where the numbers are bad:
  * every warning fires. The fast run is the one accepted as the snapshot. */
class WarningCases(slow: Boolean = false) extends TestSuite {
  def testThroughput(t: TestCaseRun): Unit = {
    t.h1("Throughput")
    t.tln("rows: 1000")
    t.warnUnder("throughput", if (slow) 3.4 else 12.5, 10.0, " k/s")
    t.tln("done")
  }
  def testLatency(t: TestCaseRun): Unit = {
    t.warnOver("p95", if (slow) 812.0 else 120.0, 250.0, " ms")
    t.warnln(!slow, "cache hit rate dropped")
    t.tln("end")
  }
  def testFreeform(t: TestCaseRun): Unit = {
    t.tln("x")
    if (slow) t.warn("index rebuild took 40 s")
    t.tln("y")
  }
  def testQuiet(t: TestCaseRun): Unit = t.tln("no warnings here")
}

/** Helper suite: warnings whose text or value is awkward. The fast run is
  * accepted; the slow run warns, and must still match the accepted book. */
class EdgeWarningCases(slow: Boolean = false) extends TestSuite {
  def testNewlines(t: TestCaseRun): Unit = {
    t.warnOver("p95\nlatency", if (slow) 900.0 else 100.0, 250.0, "ms\n")
    t.warnln(!slow, "two\nlines")
    t.tln("end")
  }
  def testNotANumber(t: TestCaseRun): Unit = {
    t.warnUnder("rate", if (slow) 0.0 / 0.0 else 5.0, 1.0, "k/s")
    t.tln("end")
  }
}

/** Meta test: a warning flags a suspicious number (a perf drop) without failing
  * the case or changing the book, and every warning of the run is collected
  * into one report, on the console and in `.out/warnings.md` / `warnings.json`.
  * Timing under -pN, GC pauses and neighbour load is too noisy to assert on, so
  * these must never turn a run red; but a large drop must be impossible to miss. */
class WarningsTest extends TestSuite {

  private def config(dir: os.Path, accept: Boolean, out: java.io.PrintStream, threads: Int = 1): RunConfig =
    RunConfig(outputDir = dir, snapshotDir = dir, verbose = false, updateSnapshots = accept,
      output = out, threads = threads)

  private def sink(dir: os.Path): java.io.PrintStream =
    new java.io.PrintStream(new java.io.FileOutputStream((dir / "runner.log").toIO, true))

  /** Accept the fast run, then run the slow one. Returns the slow run's result
    * and its console output (colours stripped). */
  private def slowRun(dir: os.Path, threads: Int = 1): (RunResult, String) = {
    new TestRunner(config(dir, accept = true, sink(dir))).runMultipleSuites(List(new WarningCases()))
    val bytes = new java.io.ByteArrayOutputStream()
    val ps = new java.io.PrintStream(bytes, true, "UTF-8")
    val r = new TestRunner(config(dir, accept = false, ps, threads)).runMultipleSuites(List(new WarningCases(slow = true)))
    r.printSummary(ps)
    (r, fansi.Str(bytes.toString("UTF-8")).plainText)
  }

  private def check(t: TestCaseRun, claim: String, ok: Boolean): Unit = {
    t.tln(s"[${if (ok) "OK" else "FAIL"}] $claim")
    if (!ok) t.fail(claim)
  }

  private def caseName(r: TestResult): String = r.testName.split("/").last

  def testWarningsKeepTheRunGreenAndTheBookStable(t: TestCaseRun): Unit = {
    t.h1("A warning never fails a case and never changes its book")
    t.tln("The fast run is accepted; the slow run fires every warning. Every case is")
    t.tln("still OK: a threshold helper writes the same number of lines either way,")
    t.tln("and `warn` writes nothing into the book.")
    t.tln()
    val dir = t.tmpDir("green")
    val (r, _) = slowRun(dir)
    t.ttable(Seq("case", "state", "warnings"),
      r.results.sortBy(caseName).map(x => Seq[Any](caseName(x), x.successState, x.warnings.size)))
    t.tln()
    check(t, "the run succeeded", r.success)
    check(t, "every case is OK", r.results.forall(_.successState == SuccessState.OK))
    check(t, "the quiet case has no warnings",
      r.results.find(caseName(_) == "quiet").exists(_.warnings.isEmpty))
    val book = os.read(dir / ".out" / "booktest" / "test" / "WarningCases" / "freeform.md")
    check(t, "warn wrote nothing into the book", !book.contains("index rebuild"))
  }

  def testEachWarningCarriesItsNumbers(t: TestCaseRun): Unit = {
    t.h1("A warning names its label, value and threshold")
    val dir = t.tmpDir("numbers")
    val (r, _) = slowRun(dir)
    r.warnings.sortBy(_._1).foreach { case (name, w) =>
      t.tln(s"${name.split("/").last}: ${w.message}")
      t.tln(s"  label=${w.label.getOrElse("-")} value=${w.value.getOrElse("-")} threshold=${w.threshold.getOrElse("-")}")
    }
    t.tln()
    check(t, "four warnings", r.warnings.size == 4)
  }

  def testTheBookShowsTheValueAndTheMarker(t: TestCaseRun): Unit = {
    t.h1("The book: the measured value always, and a marker when it crossed")
    val dir = t.tmpDir("book")
    slowRun(dir)
    val book = dir / ".out" / "booktest" / "test" / "WarningCases"
    val accepted = dir / "booktest" / "test" / "WarningCases"
    t.h2("accepted (fast run)")
    os.read.lines(accepted / "latency.md").foreach(l => t.tln(l))
    t.h2("slow run")
    os.read.lines(book / "latency.md").foreach(l => t.tln(l))
  }

  def testTheConsoleShowsWarnings(t: TestCaseRun): Unit = {
    t.h1("The console: a count per case and a list at the end")
    val dir = t.tmpDir("console")
    val (_, console) = slowRun(dir)
    val lines = console.linesIterator.toList
    check(t, "the latency case's line counts its two warnings",
      lines.exists(l => l.contains("ok") && l.contains("2 warnings")))
    check(t, "the summary says how many warnings the run had",
      lines.exists(_.contains("4 warnings")))
    check(t, "the summary lists the free-form warning with its case",
      lines.exists(l => l.contains("freeform") && l.contains("index rebuild took 40 s")))
    check(t, "the summary points at the report file", console.contains("warnings.md"))
  }

  def testTheReportFiles(t: TestCaseRun): Unit = {
    t.h1("The report files, for a person or an agent after the run")
    val dir = t.tmpDir("report")
    slowRun(dir)
    val md = dir / ".out" / "warnings.md"
    val js = dir / ".out" / "warnings.json"
    check(t, "warnings.md exists", os.exists(md))
    check(t, "warnings.json exists", os.exists(js))
    if (os.exists(md)) {
      val text = os.read(md)
      check(t, "warnings.md names each case by its full path",
        text.contains("booktest/test/WarningCases/throughput") && text.contains("booktest/test/WarningCases/freeform"))
      check(t, "warnings.md gives the value and threshold", text.contains("3.4") && text.contains("10"))
    }
    if (os.exists(js)) {
      val j = ujson.read(os.read(js))
      val ws = j("warnings").arr
      t.tln(s"json warnings: ${ws.size}")
      check(t, "the json lists four warnings", ws.size == 4)
      val tp = ws.find(_("case").str.endsWith("/throughput"))
      check(t, "the json carries the throughput's value and threshold",
        tp.exists(w => w("value").num == 3.4 && w("threshold").num == 10.0))
      check(t, "the json records the run's parallelism", j("run")("threads").num == 1)
      check(t, "the json records the run's time and JVM",
        j("run").obj.contains("timestamp") && j("run").obj.contains("java"))
    }
  }

  def testAQuietRunLeavesAnEmptyReport(t: TestCaseRun): Unit = {
    t.h1("A run without warnings replaces an old report with an empty one")
    t.tln("A stale report from an earlier run must not be read as this run's.")
    t.tln()
    val dir = t.tmpDir("quiet")
    slowRun(dir)
    new TestRunner(config(dir, accept = false, sink(dir))).runMultipleSuites(List(new WarningCases()))
    val ws = ujson.read(os.read(dir / ".out" / "warnings.json"))("warnings").arr
    t.tln(s"warnings after the fast run: ${ws.size}")
    check(t, "the report is empty", ws.isEmpty)
  }

  private def edgeRuns(dir: os.Path): (RunResult, String) = {
    new TestRunner(config(dir, accept = true, sink(dir))).runMultipleSuites(List(new EdgeWarningCases()))
    val r = new TestRunner(config(dir, accept = false, sink(dir))).runMultipleSuites(List(new EdgeWarningCases(slow = true)))
    (r, os.read(dir / ".out" / "warnings.json"))
  }

  def testANewlineInAWarningDoesNotChangeTheBook(t: TestCaseRun): Unit = {
    t.h1("A newline in a label, unit or message stays on one book line")
    t.tln("Otherwise the warning would add book lines only when it fires: a DIFF.")
    t.tln()
    val dir = t.tmpDir("newlines")
    val (r, _) = edgeRuns(dir)
    val st = r.results.find(_.testName.endsWith("/newlines")).map(_.successState)
    t.tln(s"newlines: ${st.getOrElse("-")}")
    os.read.lines(dir / ".out" / "booktest" / "test" / "EdgeWarningCases" / "newlines.md").foreach(l => t.tln(s"  | $l"))
    check(t, "the case that warned is OK", st.contains(SuccessState.OK))
  }

  def testNotANumberWarns(t: TestCaseRun): Unit = {
    t.h1("A value that is not a number warns (a 0/0 throughput must not pass)")
    val dir = t.tmpDir("nan")
    val (r, json) = edgeRuns(dir)
    val ws = r.results.find(_.testName.endsWith("/notANumber")).map(_.warnings).getOrElse(Nil)
    ws.foreach(w => t.tln(w.message))
    check(t, "the NaN raised a warning", ws.size == 1)
    check(t, "the case is OK", r.results.find(_.testName.endsWith("/notANumber")).exists(_.successState == SuccessState.OK))
    val v = ujson.read(json)("warnings").arr.find(_("case").str.endsWith("/notANumber")).map(_("value"))
    t.tln(s"json value: ${v.map(ujson.write(_)).getOrElse("-")}")
    check(t, "the json is valid and writes NaN as a string", v.contains(ujson.Str("NaN")))
  }

  def testTheJsonDescribesEachWarning(t: TestCaseRun): Unit = {
    t.h1("The json names each warning's kind and unit, and its own version")
    val dir = t.tmpDir("fields")
    slowRun(dir)
    val j = ujson.read(os.read(dir / ".out" / "warnings.json"))
    t.tln(s"version: ${j.obj.get("version").map(ujson.write(_)).getOrElse("-")}")
    j("warnings").arr.sortBy(_("case").str).foreach { w =>
      val o = w.obj
      t.tln(s"${o("case").str.split("/").last}: kind=${o.get("kind").map(_.str).getOrElse("-")} unit=${o.get("unit").map(_.str).getOrElse("-")}")
    }
    check(t, "the json has a version", j.obj.contains("version"))
  }

  /** The slow run, then a second run that skips every case: `-c` (nothing to
    * redo after an all-OK run) or the result cache (every case cached). */
  private def skippedRun(t: TestCaseRun, name: String, viaCache: Boolean): (Int, Int, String) = {
    val dir = t.tmpDir(name)
    new TestRunner(config(dir, accept = true, sink(dir))).runMultipleSuites(List(new WarningCases()))
    val first = config(dir, accept = false, sink(dir)).copy(useCache = viaCache)
    new TestRunner(first).runMultipleSuites(List(new WarningCases(slow = true)))
    val second = if (viaCache) first else first.copy(continueMode = true)
    new TestRunner(second).runMultipleSuites(List(new WarningCases(slow = true)))
    val j = ujson.read(os.read(dir / ".out" / "warnings.json"))
    val ws = j("warnings").arr
    val stale = ws.count(_.obj.get("stale").contains(ujson.Bool(true)))
    (ws.size, stale, os.read(dir / ".out" / "warnings.md"))
  }

  def testSkippedCasesKeepTheirWarnings(t: TestCaseRun): Unit = {
    t.h1("Cases skipped by -c or the result cache keep their last warnings")
    t.tln("They do not run, so they cannot re-raise them. The report carries them")
    t.tln("forward, marked as not re-checked, instead of reporting zero.")
    t.tln()
    Seq("continue" -> false, "cache" -> true).foreach { case (how, viaCache) =>
      val (all, stale, md) = skippedRun(t, how, viaCache)
      t.tln(s"$how: $all warnings in the report, $stale marked stale")
      check(t, s"$how: all four warnings are still reported", all == 4)
      check(t, s"$how: all four are marked stale", stale == 4)
      check(t, s"$how: warnings.md says they were not re-checked", md.contains("not re-checked"))
    }
  }

  def testParallelRunsCollectWarningsToo(t: TestCaseRun): Unit = {
    t.h1("-p2 collects the same warnings")
    val dir = t.tmpDir("parallel")
    val (r, console) = slowRun(dir, threads = 2)
    t.tln(s"warnings: ${r.warnings.size}")
    check(t, "four warnings under -p2", r.warnings.size == 4)
    check(t, "every case is OK", r.results.forall(_.successState == SuccessState.OK))
    check(t, "the console counts them", console.contains("4 warnings"))
  }
}
