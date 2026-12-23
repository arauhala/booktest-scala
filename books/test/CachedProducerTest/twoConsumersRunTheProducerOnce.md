# -C -p2: two consumers that both need the producer's value run it once

Both miss, the producer is a cache hit with no value, and each consumer
would run the producer itself: two writers of the same .tmp, .md and .bin.

producer runs: 1
[OK] both consumers pass
[OK] the producer ran exactly once
