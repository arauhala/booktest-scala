package booktest.test

import booktest._

/** Helper suite for CachedProducerTest: a producer and its consumer. */
class CachedProducerCases extends TestSuite {
  def testProducer(t: TestCaseRun): String = { t.tln("producing"); "the value" }
  @DependsOn(Array("testProducer"))
  def testConsumer(t: TestCaseRun, v: String): Unit = t.tln(s"got: $v")
}

/** Helper suite: one producer, two consumers. The producer counts its runs and
  * takes a moment, so two consumers that both need its value overlap. */
class TwoConsumerCases extends TestSuite {
  def testProducer(t: TestCaseRun): String = {
    TwoConsumerCases.runs.incrementAndGet()
    // Two overlapping runs both get through at once; a single run waits out
    // the timeout. So when two runs CAN overlap, they do, deterministically.
    val latch = TwoConsumerCases.entered
    latch.countDown()
    latch.await(3, java.util.concurrent.TimeUnit.SECONDS)
    t.tln("producing"); "the value"
  }
  @DependsOn(Array("testProducer"))
  def testConsumerA(t: TestCaseRun, v: String): Unit = t.tln(s"got: $v")
  @DependsOn(Array("testProducer"))
  def testConsumerB(t: TestCaseRun, v: String): Unit = t.tln(s"got: $v")
}
object TwoConsumerCases {
  val runs = new java.util.concurrent.atomic.AtomicInteger(0)
  @volatile var entered = new java.util.concurrent.CountDownLatch(0)
}

/** Meta test: under the result cache (-C), a consumer that must run while its
  * producer is a cache hit still gets the producer's value.
  *
  * On a fresh checkout (a CI runner) the committed manifest says the producer
  * passed, but its `.bin`, the value it returned, is not there: `.out` is not
  * committed. A cache hit runs nothing, so it cannot supply the value. Before,
  * the consumer then failed with "auto-run but produced no cached value"; now a
  * producer whose value is needed and missing runs for real. */
class CachedProducerTest extends TestSuite {

  private def cfg(dir: os.Path, threads: Int = 1): RunConfig = {
    val log = new java.io.PrintStream(new java.io.FileOutputStream((dir / "runner.log").toIO, true))
    RunConfig(outputDir = dir, snapshotDir = dir, verbose = false, output = log, threads = threads)
  }

  private def check(t: TestCaseRun, claim: String, ok: Boolean): Unit = {
    t.tln(s"[${if (ok) "OK" else "FAIL"}] $claim")
    if (!ok) t.fail(claim)
  }

  /** Accept, record both cases in the manifest, then make the consumer's entry
    * miss (its key changed) and drop `.out` (a fresh checkout). */
  private def freshCheckoutWithStaleConsumer(dir: os.Path): Unit = {
    staleConsumer(dir)
    os.remove.all(dir / ".out")
  }

  /** Accept, record both cases in the manifest, then make the consumer's entry
    * miss by rewriting its hash. `.out` is left as the last run left it, so the
    * producer's `.bin` is on disk, as on a developer machine or a reused box. */
  private def staleConsumer(dir: os.Path): Unit = {
    new TestRunner(cfg(dir).copy(updateSnapshots = true)).runMultipleSuites(List(new CachedProducerCases()))
    val r = new TestRunner(cfg(dir).copy(useCache = true)).runMultipleSuites(List(new CachedProducerCases()))
    require(r.success, "premise: the cached run passed")
    val manifest = dir / Fingerprint.ManifestName
    os.write.over(manifest, os.read.lines(manifest).map { l =>
      if (l.contains("/consumer ")) l.replaceAll(" [0-9a-f]+$", " deadbeef") else l
    }.mkString("\n") + "\n")
  }

  private def runIt(t: TestCaseRun, name: String, threads: Int, keepOut: Boolean = false): Unit = {
    val dir = t.tmpDir(name)
    if (keepOut) staleConsumer(dir) else freshCheckoutWithStaleConsumer(dir)
    val r = new TestRunner(cfg(dir, threads).copy(useCache = true)).runMultipleSuites(List(new CachedProducerCases()))
    r.results.sortBy(_.testName).foreach { x =>
      t.tln(s"${x.testName.split("/").last}: ${x.successState}")
      if (x.successState != SuccessState.OK) x.diff.foreach(d => t.iln(s"  ${d.linesIterator.take(3).mkString(" / ")}"))
    }
    val consumer = r.results.find(_.testName.endsWith("/consumer"))
    val out = dir / ".out" / "booktest" / "test" / "CachedProducerCases" / "consumer.md"
    check(t, "premise: the consumer's entry missed, so it ran", consumer.exists(!_.skipped))
    check(t, "the consumer passes", consumer.exists(_.successState == SuccessState.OK))
    check(t, "the consumer got the producer's value", os.exists(out) && os.read(out).contains("got: the value"))
  }

  def testConsumerOfACachedProducer(t: TestCaseRun): Unit = {
    t.h1("-C, fresh checkout: the consumer runs, the producer is a cache hit")
    runIt(t, "seq", threads = 1)
  }

  def testConsumerOfACachedProducerParallel(t: TestCaseRun): Unit = {
    t.h1("-C -p2: the same")
    runIt(t, "par", threads = 2)
  }

  def testConsumerOfACachedProducerWithOut(t: TestCaseRun): Unit = {
    t.h1("-C, .out kept from the last run: the consumer runs, the producer is a cache hit")
    t.tln("The producer's .bin is on disk, but it is scheduled in this run, so the")
    t.tln("consumer does not read it: the value must come from this run.")
    t.tln()
    runIt(t, "seq-out", threads = 1, keepOut = true)
  }

  def testConsumerOfACachedProducerWithOutParallel(t: TestCaseRun): Unit = {
    t.h1("-C -p4, .out kept from the last run: the same")
    runIt(t, "par-out", threads = 4, keepOut = true)
  }

  def testTwoConsumersRunTheProducerOnce(t: TestCaseRun): Unit = {
    t.h1("-C -p2: two consumers that both need the producer's value run it once")
    t.tln("Both miss, the producer is a cache hit with no value, and each consumer")
    t.tln("would run the producer itself: two writers of the same .tmp, .md and .bin.")
    t.tln()
    val dir = t.tmpDir("two")
    new TestRunner(cfg(dir).copy(updateSnapshots = true)).runMultipleSuites(List(new TwoConsumerCases()))
    new TestRunner(cfg(dir).copy(useCache = true)).runMultipleSuites(List(new TwoConsumerCases()))
    val manifest = dir / Fingerprint.ManifestName
    os.write.over(manifest, os.read.lines(manifest).filterNot(l => l.contains("/consumerA ") || l.contains("/consumerB ")).mkString("\n") + "\n")
    os.remove.all(dir / ".out")
    TwoConsumerCases.runs.set(0)
    TwoConsumerCases.entered = new java.util.concurrent.CountDownLatch(2)
    val r = new TestRunner(cfg(dir, threads = 2).copy(useCache = true)).runMultipleSuites(List(new TwoConsumerCases()))
    t.tln(s"producer runs: ${TwoConsumerCases.runs.get}")
    check(t, "both consumers pass", r.results.filter(_.testName.contains("/consumer")).forall(_.successState == SuccessState.OK))
    check(t, "the producer ran exactly once", TwoConsumerCases.runs.get == 1)
  }

  def testAProducerNobodyNeedsStaysSkipped(t: TestCaseRun): Unit = {
    t.h1("A producer whose consumer is also a cache hit is still skipped")
    t.tln("Only a value that is actually needed makes a cached producer run.")
    t.tln()
    val dir = t.tmpDir("all-cached")
    new TestRunner(cfg(dir).copy(updateSnapshots = true)).runMultipleSuites(List(new CachedProducerCases()))
    new TestRunner(cfg(dir).copy(useCache = true)).runMultipleSuites(List(new CachedProducerCases()))
    os.remove.all(dir / ".out")
    val r = new TestRunner(cfg(dir).copy(useCache = true)).runMultipleSuites(List(new CachedProducerCases()))
    val producerRan = os.exists(dir / ".out" / "booktest" / "test" / "CachedProducerCases" / "producer.md")
    check(t, "the run passes", r.success)
    check(t, "the producer did not run", !producerRan)
  }
}
