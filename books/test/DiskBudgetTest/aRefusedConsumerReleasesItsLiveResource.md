# A refused consumer releases its reservation on a live resource

Otherwise the resource stays open until the end of the run, holding its
ports, memory and disk.

consumerA: DIFF
consumerB: FAIL
observer: DIFF
[OK] consumerB was refused
[OK] the resource was closed when its last consumer was done
