# -C, .out kept from the last run: the consumer runs, the producer is a cache hit

The producer's .bin is on disk, but it is scheduled in this run, so the
consumer does not read it: the value must come from this run.

consumer: OK
producer: OK
[OK] premise: the consumer's entry missed, so it ran
[OK] the consumer passes
[OK] the consumer got the producer's value
