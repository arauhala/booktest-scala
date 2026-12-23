package booktest

/** A warning raised by a case: a suspicious result (typically a performance
  * number past a threshold) that must be SEEN but must not fail the case. Timing
  * under -pN, GC pauses and neighbour load is too noisy to assert on; a warning
  * keeps the run green and the book stable while still being impossible to miss.
  *
  * @param message   what a person reads
  * @param label     the measured quantity, for threshold warnings
  * @param value     the measured value, for threshold warnings (may be NaN)
  * @param threshold the threshold it crossed, for threshold warnings
  * @param unit      the value's unit, for threshold warnings
  * @param kind      "over" / "under" (threshold), "check" (warnln), "note" (warn)
  */
case class Warning(
  message: String,
  label: Option[String] = None,
  value: Option[Double] = None,
  threshold: Option[Double] = None,
  unit: Option[String] = None,
  kind: String = "note"
)

/** Writes the run's warnings to `<outputDir>/.out/warnings.md` and
  * `warnings.json`. Both are rewritten on every run, so a stale report from an
  * earlier run is never read as this run's.
  *
  * A case skipped by the result cache or by -c does not run, so it cannot
  * re-raise its warnings. Its warnings from the previous report are carried
  * forward marked `stale` ("not re-checked"), rather than silently dropped: a
  * run that warns, followed by `-c`, must not report zero. */
object WarningsReport {
  val Version = 1

  /** A number as a person writes it: 812.0 -> "812", 3.40 -> "3.4". */
  def fmt(d: Double): String =
    if (d.isNaN || d.isInfinite) d.toString
    else java.math.BigDecimal.valueOf(d).stripTrailingZeros.toPlainString

  def countText(n: Int): String = if (n == 1) "1 warning" else s"$n warnings"

  /** JSON has no NaN or infinity: those are written as strings. */
  private def num(d: Double): ujson.Value = if (d.isNaN || d.isInfinite) ujson.Str(d.toString) else ujson.Num(d)
  private def unnum(v: ujson.Value): Option[Double] = v match {
    case ujson.Num(d) => Some(d)
    case ujson.Str(s) => scala.util.Try(s.toDouble).toOption
    case _            => None
  }

  /** The warnings of `cases` in the report at `outDir`, if one can be read.
    * Anything unreadable means no carried-forward warnings, never a failure. */
  def previous(outDir: os.Path, cases: Set[String]): List[(String, Warning)] =
    if (cases.isEmpty) Nil
    else try {
      val f = outDir / "warnings.json"
      if (!os.exists(f)) Nil
      else ujson.read(os.read(f))("warnings").arr.toList.flatMap { w =>
        val o = w.obj
        val name = o("case").str
        if (!cases(name)) None
        else Some(name -> Warning(
          message = o("message").str,
          label = o.get("label").map(_.str),
          value = o.get("value").flatMap(unnum),
          threshold = o.get("threshold").flatMap(unnum),
          unit = o.get("unit").map(_.str),
          kind = o.get("kind").map(_.str).getOrElse("note")))
      }
    } catch { case scala.util.control.NonFatal(_) => Nil }

  /** @param stale warnings of skipped cases, carried from the previous report */
  def write(outDir: os.Path, warnings: Seq[(String, Warning)], stale: Seq[(String, Warning)],
            threads: Int, cases: Int, skipped: Int): Unit = {
    os.makeDir.all(outDir)
    val timestamp = java.time.Instant.now().toString
    val javaVersion = System.getProperty("java.version")
    val fresh = warnings.sortBy(_._1)
    val old = stale.sortBy(_._1)

    val md = new StringBuilder
    md.append("# Warnings\n\n")
    md.append(s"${countText(fresh.size)} in $cases cases. Run $timestamp, threads $threads, java $javaVersion.\n")
    if (skipped > 0)
      md.append(s"$skipped cases were skipped (result cache or -c); their warnings were not re-checked.\n")
    if (fresh.nonEmpty) {
      md.append("\nA warning does not fail its case. Before acting on one, re-run the case alone\n")
      md.append("(-p1): a warning that does not reproduce was likely GC or neighbour load.\n\n")
      fresh.foreach { case (name, w) => md.append(s"- `$name`: ${w.message}\n") }
    }
    if (old.nonEmpty) {
      md.append(s"\n## Not re-checked: ${countText(old.size)} from an earlier run, on skipped cases\n\n")
      old.foreach { case (name, w) => md.append(s"- `$name`: ${w.message}\n") }
    }

    def entry(name: String, w: Warning, isStale: Boolean): ujson.Value = {
      val o = ujson.Obj("case" -> name, "message" -> w.message, "kind" -> w.kind, "stale" -> isStale)
      w.label.foreach(l => o("label") = l)
      w.value.foreach(v => o("value") = num(v))
      w.threshold.foreach(v => o("threshold") = num(v))
      w.unit.foreach(u => o("unit") = u)
      o
    }
    val json = ujson.Obj(
      "version" -> Version,
      "run" -> ujson.Obj(
        "timestamp" -> timestamp,
        "threads" -> threads,
        "java" -> javaVersion,
        "cases" -> cases,
        "skipped" -> skipped),
      "warnings" -> ujson.Arr.from(
        fresh.map { case (n, w) => entry(n, w, false) } ++ old.map { case (n, w) => entry(n, w, true) }))

    // Write next to the target, then move over it: a reader never sees half a file.
    def atomic(name: String, text: String): Unit = {
      val tmp = outDir / s".$name.tmp"
      os.write.over(tmp, text)
      try os.move(tmp, outDir / name, replaceExisting = true, atomicMove = true)
      catch { case _: java.nio.file.AtomicMoveNotSupportedException => os.move(tmp, outDir / name, replaceExisting = true) }
    }
    atomic("warnings.md", md.toString)
    atomic("warnings.json", ujson.write(json, indent = 2))
  }
}
