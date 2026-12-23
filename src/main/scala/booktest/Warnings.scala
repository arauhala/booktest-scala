package booktest

/** A warning raised by a case: a suspicious result (typically a performance
  * number past a threshold) that must be SEEN but must not fail the case. Timing
  * under -pN, GC pauses and neighbour load is too noisy to assert on; a warning
  * keeps the run green and the book stable while still being impossible to miss.
  *
  * @param message   what a person reads
  * @param label     the measured quantity, for threshold warnings
  * @param value     the measured value, for threshold warnings
  * @param threshold the threshold it crossed, for threshold warnings
  */
case class Warning(
  message: String,
  label: Option[String] = None,
  value: Option[Double] = None,
  threshold: Option[Double] = None
)

/** Writes the run's warnings to `<outputDir>/.out/warnings.md` and
  * `warnings.json`. Both are rewritten on every run, empty when there were none,
  * so a stale report from an earlier run is never read as this run's. */
object WarningsReport {

  /** A number as a person writes it: 812.0 -> "812", 3.40 -> "3.4". */
  def fmt(d: Double): String =
    if (d.isNaN || d.isInfinite) d.toString
    else java.math.BigDecimal.valueOf(d).stripTrailingZeros.toPlainString

  def countText(n: Int): String = if (n == 1) "1 warning" else s"$n warnings"

  def write(outDir: os.Path, warnings: Seq[(String, Warning)], threads: Int, cases: Int): Unit = {
    os.makeDir.all(outDir)
    val timestamp = java.time.Instant.now().toString
    val javaVersion = System.getProperty("java.version")
    val sorted = warnings.sortBy(_._1)

    val md = new StringBuilder
    md.append("# Warnings\n\n")
    md.append(s"${countText(sorted.size)} in $cases cases. Run $timestamp, threads $threads, java $javaVersion.\n")
    if (sorted.nonEmpty) {
      md.append("\nA warning does not fail its case. Before acting on one, re-run the case alone\n")
      md.append("(-p1): a warning that does not reproduce was likely GC or neighbour load.\n\n")
      sorted.foreach { case (name, w) =>
        md.append(s"- `$name`: ${w.message}\n")
      }
    }
    os.write.over(outDir / "warnings.md", md.toString)

    val json = ujson.Obj(
      "run" -> ujson.Obj(
        "timestamp" -> timestamp,
        "threads" -> threads,
        "java" -> javaVersion,
        "cases" -> cases),
      "warnings" -> ujson.Arr.from(sorted.map { case (name, w) =>
        val o = ujson.Obj("case" -> name, "message" -> w.message)
        w.label.foreach(l => o("label") = l)
        w.value.foreach(v => o("value") = v)
        w.threshold.foreach(v => o("threshold") = v)
        o
      }))
    os.write.over(outDir / "warnings.json", ujson.write(json, indent = 2))
  }
}
