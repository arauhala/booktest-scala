package booktest

/** A free-space floor for the disk a run writes to (`--min-free`,
  * `BOOKTEST_MIN_FREE`): either a size (`10G`, `512M`, `2048K`, `1T`, plain
  * bytes) or a share of the disk (`5%`).
  *
  * Before a case starts, the runner checks the free space under its output
  * directory. Below the floor the case is not started: it FAILs at once with a
  * "disk budget" message. A full disk mid-run fails a case somewhere arbitrary,
  * corrupts its output, and takes the next job on the box down with it; a run
  * that stops at the floor fails in seconds and says why. */
case class DiskFloor(spec: String, bytes: Option[Long], percent: Option[Double]) {
  /** The floor in bytes on a disk of `total` bytes. */
  def floorFor(total: Long): Long = bytes.getOrElse((total * percent.get / 100.0).toLong)

  override def toString: String = (bytes, percent) match {
    case (Some(b), _) => s"$b bytes"
    case (_, Some(p)) => s"${WarningsReport.fmt(p)}% of the disk"
    case _            => spec
  }
}

object DiskFloor {
  private val Size = """(?i)^(\d+(?:\.\d+)?)\s*([KMGT]?)B?$""".r
  private val Share = """^(\d+(?:\.\d+)?)\s*%$""".r

  def parse(spec: String): DiskFloor = spec.trim match {
    case Size(n, unit) =>
      val mult = unit.toUpperCase match {
        case ""  => 1L
        case "K" => 1L << 10
        case "M" => 1L << 20
        case "G" => 1L << 30
        case "T" => 1L << 40
      }
      val b = try (BigDecimal(n) * mult).setScale(0, BigDecimal.RoundingMode.DOWN).toLongExact
              catch { case _: ArithmeticException =>
                throw new IllegalArgumentException(s"--min-free: '$spec' is too large") }
      DiskFloor(spec.trim, Some(b), None)
    case Share(n) if n.toDouble < 100 =>
      DiskFloor(spec.trim, None, Some(n.toDouble))
    case _ =>
      throw new IllegalArgumentException(
        s"--min-free: cannot read '$spec'; use a size such as 10G, 512M, 2048K, 1T, or a share such as 5%")
  }

  /** 10737418240 -> "10.0 GiB". */
  def human(b: Long): String = {
    val units = Seq("bytes", "KiB", "MiB", "GiB", "TiB", "PiB")
    var v = b.toDouble; var i = 0
    while (v >= 1024 && i < units.length - 1) { v /= 1024; i += 1 }
    if (i == 0) s"$b bytes" else String.format(java.util.Locale.ROOT, "%.1f %s", Double.box(v), units(i))
  }

  /** Right(None) when `dir`'s disk has at least `floor` free; Right(reason) with
    * the one-line reason each case that is not started reports; Left when the
    * disk cannot be inspected (not a reason to stop the run). */
  def check(dir: os.Path, floor: DiskFloor, probe: os.Path => (Long, Long) = fileStore): Either[Throwable, Option[String]] =
    status(dir, floor, probe).map(_.map { case (p, free, min) =>
      s"disk budget: ${human(free)} free under $p, below --min-free ${floor.spec} (${human(min)}); not started"
    })

  /** The run-start banner: the same check, with what to do about it. */
  def banner(dir: os.Path, floor: DiskFloor, probe: os.Path => (Long, Long) = fileStore): Either[Throwable, Option[String]] =
    status(dir, floor, probe).map(_.map { case (p, free, min) =>
      s"disk budget: only ${human(free)} free on the disk of $p, below the floor --min-free ${floor.spec} " +
      s"(${human(min)}). No case will start. Free some space (old books/.out trees are the usual " +
      "suspect) or lower the floor."
    })

  /** (usable, total) bytes of the disk holding `dir`, or of its nearest
    * existing parent. */
  val fileStore: os.Path => (Long, Long) = dir => {
    var p = dir
    while (!os.exists(p) && p != os.root) p = p / os.up
    val store = java.nio.file.Files.getFileStore(p.toNIO)
    (store.getUsableSpace, store.getTotalSpace)
  }

  /** Left: the disk could not be inspected. Right(None): at or above the floor. */
  private def status(dir: os.Path, floor: DiskFloor, probe: os.Path => (Long, Long)): Either[Throwable, Option[(os.Path, Long, Long)]] =
    try {
      val (free, total) = probe(dir)
      val min = floor.floorFor(total)
      Right(if (free >= min) None else Some((dir, free, min)))
    } catch { case scala.util.control.NonFatal(e) => Left(e) }
}
