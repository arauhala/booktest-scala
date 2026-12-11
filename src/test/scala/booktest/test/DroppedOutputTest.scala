package booktest.test

import booktest._

/** Helper suite for DroppedOutputTest: one book with two sections. `drop` names
  * the lines the code stops printing; with `drop` empty it prints the whole book. */
class DroppedOutputCases(drop: Set[String] = Set.empty) extends TestSuite {
  private def l(t: TestCaseRun, label: String, s: String): Unit = if (!drop(label)) t.tln(s)

  def testBook(t: TestCaseRun): Unit = {
    t.h1("Book")
    l(t, "middle", "[OK] a check in the middle")
    t.tln("text after the middle check")
    l(t, "sectionTail1", "[OK] the section's second-to-last check")
    l(t, "sectionTail2", "[OK] the section's last check")
    t.h2("Second section")
    t.tln("second section body")
    l(t, "beforeBlank", "[OK] a check before a blank line")
    t.tln()
    t.tln("after the blank line")
    l(t, "trailing1", "[OK] the book's second-to-last check")
    l(t, "trailing2", "[OK] the book's last check")
  }
}

/** Helper suite: a heading right after a line written without a newline, by
  * `t` or by `i`. The output is the same every run, so both must stay OK. */
class PartialLineCases extends TestSuite {
  def testTestedPartialLine(t: TestCaseRun): Unit = {
    t.h1("Top"); t.tln("x"); t.t("value: 1"); t.h2("H"); t.tln("y")
  }
  def testInfoPartialLine(t: TestCaseRun): Unit = {
    t.tln("intro"); t.i("took 1 ms"); t.h1("A"); t.tln("a")
  }
}

/** Helper suite: sections printed in another order than the snapshot's. The
  * snapshot is always A, B, C, D; `order` is what the code prints. */
class ReorderCases(order: Seq[String] = Seq("A", "B", "C", "D")) extends TestSuite {
  def testSections(t: TestCaseRun): Unit = order.foreach { n =>
    t.h1(n); t.tln(s"[OK] $n check")
  }
}

/** Helper suite: the snapshot has two sections with the same heading; the
  * second run drops the first of them and adds an info line before it. */
class DuplicateHeadingCases(dropFirst: Boolean = false) extends TestSuite {
  def testDuplicateHeading(t: TestCaseRun): Unit = {
    t.h1("A"); t.tln("a")
    if (dropFirst) t.iln("extra info")
    if (!dropFirst) { t.h1("B"); t.tln("[OK] first b") }
    t.h1("B"); t.tln("second b")
  }
}

/** Meta test: output that DISAPPEARS is a difference wherever it was in the
  * book. Before, a line at the end of the book, or at the end of a section
  * (just before a heading), could be deleted and the case still passed: so a
  * check printed last could vanish without the snapshot noticing. */
class DroppedOutputTest extends TestSuite {

  private def config(dir: os.Path, accept: Boolean): RunConfig = {
    val log = new java.io.PrintStream(new java.io.FileOutputStream((dir / "runner.log").toIO, true))
    RunConfig(outputDir = dir, snapshotDir = dir, verbose = false, updateSnapshots = accept, output = log)
  }

  /** Accept the full book, then run again without `drop`. Returns the verdict
    * and whether the diff report names every dropped line. */
  private def dropRun(t: TestCaseRun, name: String, drop: Set[String]): (SuccessState, Boolean) = {
    val dir = t.tmpDir(name)
    new TestRunner(config(dir, accept = true)).runSuite(new DroppedOutputCases())
    val full = os.read(dir / "booktest" / "test" / "DroppedOutputCases" / "book.md")
    val r = new TestRunner(config(dir, accept = false)).runSuite(new DroppedOutputCases(drop)).results.head
    val report = fansi.Str(r.diff.getOrElse("")).plainText
    val out = os.read(dir / ".out" / "booktest" / "test" / "DroppedOutputCases" / "book.md").split("\n").toSet
    val droppedLines = full.split("\n").filter(l => l.trim.nonEmpty && !out.contains(l))
    (r.successState, droppedLines.nonEmpty && droppedLines.forall(report.contains))
  }

  /** `mustName`: the report must list the dropped lines. Required where this
    * check is new (end of book, end of section). Before a blank line, the
    * existing line-by-line comparison already gives DIFF but reports the
    * misaligned lines that follow, so only the verdict is pinned there. */
  private def expectDiff(t: TestCaseRun, what: String, drop: Set[String], mustName: Boolean = true): Unit = {
    val (state, named) = dropRun(t, what.replace(' ', '-'), drop)
    t.tln(s"dropped: ${drop.toSeq.sorted.mkString(", ")}")
    t.tln(s"verdict: $state")
    t.tln(s"diff report names the dropped line(s): $named")
    if (state != SuccessState.DIFF) t.fail(s"$what: expected DIFF, got $state")
    if (mustName && !named) t.fail(s"$what: the diff report does not name the dropped line(s)")
  }

  def testUnchangedOutputStillPasses(t: TestCaseRun): Unit = {
    t.h1("Unchanged output is still OK")
    val dir = t.tmpDir("unchanged")
    new TestRunner(config(dir, accept = true)).runSuite(new DroppedOutputCases())
    val r = new TestRunner(config(dir, accept = false)).runSuite(new DroppedOutputCases()).results.head
    t.tln(s"verdict: ${r.successState}")
    if (r.successState != SuccessState.OK) t.fail(s"expected OK, got ${r.successState}")
  }

  def testUnchangedPartialLineBeforeAHeadingStillPasses(t: TestCaseRun): Unit = {
    t.h1("A heading right after a line without a newline: unchanged output is OK")
    t.tln("`t(\"value: 1\")` or `i(\"took 1 ms\")` with no newline, then a heading. The partial")
    t.tln("line is still consuming its snapshot line when the heading starts, so that")
    t.tln("line is not missing.")
    t.tln()
    val dir = t.tmpDir("partial")
    new TestRunner(config(dir, accept = true)).runSuite(new PartialLineCases())
    val rs = new TestRunner(config(dir, accept = false)).runSuite(new PartialLineCases()).results
    rs.sortBy(_.testName).foreach { r =>
      val name = r.testName.split("/").last
      t.tln(s"$name: ${r.successState}")
      if (r.successState != SuccessState.OK) t.fail(s"$name: unchanged output gave ${r.successState}")
    }
  }

  private def reorderRun(t: TestCaseRun, name: String, order: Seq[String]): TestResult = {
    val dir = t.tmpDir(name)
    new TestRunner(config(dir, accept = true)).runSuite(new ReorderCases())
    new TestRunner(config(dir, accept = false)).runSuite(new ReorderCases(order)).results.head
  }

  def testReorderedSectionsStillPass(t: TestCaseRun): Unit = {
    t.h1("Sections printed in another order, nothing missing: OK")
    t.tln("A heading's seek wraps around the snapshot, so sections may come in a")
    t.tln("different order (hash-map iteration, parallel collections). The lines a seek")
    t.tln("skips are only missing if no later section prints them.")
    t.tln()
    val r = reorderRun(t, "reordered", Seq("B", "A", "C", "D"))
    t.tln(s"snapshot A, B, C, D; output B, A, C, D: ${r.successState}")
    if (r.successState != SuccessState.OK) t.fail(s"reordered sections gave ${r.successState}")
  }

  def testReorderedBookWithADroppedSection(t: TestCaseRun): Unit = {
    t.h1("Sections reordered AND one dropped: DIFF, naming the dropped section")
    val r = reorderRun(t, "reordered-dropped", Seq("B", "A", "D"))
    val report = fansi.Str(r.diff.getOrElse("")).plainText
    val named = report.contains("[OK] C check")
    val wrongly = Seq("A", "B", "D").filter(n => report.linesIterator.exists(l => l.startsWith("-") && l.contains(s"[OK] $n check")))
    t.tln(s"snapshot A, B, C, D; output B, A, D: ${r.successState}")
    t.tln(s"report names section C's check as missing: $named")
    t.tln(s"sections wrongly reported missing: ${if (wrongly.isEmpty) "none" else wrongly.mkString(", ")}")
    if (r.successState != SuccessState.DIFF) t.fail(s"expected DIFF, got ${r.successState}")
    if (!named) t.fail("the report does not name the dropped section's check")
    if (wrongly.nonEmpty) t.fail(s"printed sections reported missing: ${wrongly.mkString(", ")}")
  }

  def testDroppedSectionBeforeASameNamedHeading(t: TestCaseRun): Unit = {
    t.h1("A section dropped before another section with the same heading: DIFF")
    t.tln("Snapshot A, B, B; output A plus an info line, then B. The info line puts")
    t.tln("the cursor on the first B heading, which the separator then consumes, so the")
    t.tln("heading's seek lands on the second B.")
    t.tln()
    val dir = t.tmpDir("dup-heading")
    new TestRunner(config(dir, accept = true)).runSuite(new DuplicateHeadingCases())
    val r = new TestRunner(config(dir, accept = false)).runSuite(new DuplicateHeadingCases(dropFirst = true)).results.head
    val named = fansi.Str(r.diff.getOrElse("")).plainText.contains("[OK] first b")
    t.tln(s"verdict: ${r.successState}")
    t.tln(s"report names the dropped check: $named")
    if (r.successState != SuccessState.DIFF) t.fail(s"expected DIFF, got ${r.successState}")
    if (!named) t.fail("the report does not name the dropped check")
  }

  def testSnapshotsLastSectionPrintedFirstIsADiff(t: TestCaseRun): Unit = {
    t.h1("Pinned: printing the snapshot's last section first is DIFF")
    t.tln("A heading's seek wraps around only while the cursor is inside the snapshot.")
    t.tln("Once the last section has been printed, the cursor is at the end and later")
    t.tln("headings cannot be found. Same as before dropped output was checked.")
    t.tln()
    val r = reorderRun(t, "last-first", Seq("D", "A", "B", "C"))
    t.tln(s"snapshot A, B, C, D; output D, A, B, C: ${r.successState}")
    if (r.successState != SuccessState.DIFF) t.fail(s"expected DIFF, got ${r.successState}")
  }

  def testTrailingLine(t: TestCaseRun): Unit = {
    t.h1("The book's last line disappears")
    expectDiff(t, "trailing line", Set("trailing2"))
  }

  def testSeveralTrailingLines(t: TestCaseRun): Unit = {
    t.h1("The book's last two lines disappear")
    expectDiff(t, "several trailing lines", Set("trailing1", "trailing2"))
  }

  def testSectionTailBeforeAHeading(t: TestCaseRun): Unit = {
    t.h1("A section's last two lines, just before a heading, disappear")
    expectDiff(t, "section tail", Set("sectionTail1", "sectionTail2"))
  }

  def testLineBeforeABlankLine(t: TestCaseRun): Unit = {
    t.h1("A line just before a blank line disappears")
    expectDiff(t, "before blank", Set("beforeBlank"), mustName = false)
  }

  def testMiddleLineControl(t: TestCaseRun): Unit = {
    t.h1("Control: a line followed by plain text disappears")
    t.tln("This one was already a DIFF before; it pins that it stays one.")
    expectDiff(t, "middle", Set("middle"), mustName = false)
  }
}
