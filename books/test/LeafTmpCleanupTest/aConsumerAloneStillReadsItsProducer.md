# A later run of the consumer alone still finds the producer's files

The producer is not re-run (its value is loaded from `.bin`), so the consumer
reads a path into the producer's `.tmp` from an earlier run. That is why a
producer must keep its `.tmp` even when it passed.

consumer alone: OK
[OK] the consumer run alone passes
