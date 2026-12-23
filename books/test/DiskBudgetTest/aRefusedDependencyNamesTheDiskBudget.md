# A dependency auto-run that the floor refuses says why

The producer's stored value is there when the run is planned, so only the
consumer is scheduled; it is gone when the consumer starts, so the consumer
auto-runs the producer, and the floor refuses that auto-run.

[OK] premise: the producer's value was stored
disk checks: 3
consumer: FAIL
[OK] the consumer FAILs
[OK] its output gives the disk budget reason
