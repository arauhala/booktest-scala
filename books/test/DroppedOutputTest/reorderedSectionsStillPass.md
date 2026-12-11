# Sections printed in another order, nothing missing: OK

A heading's seek wraps around the snapshot, so sections may come in a
different order (hash-map iteration, parallel collections). The lines a seek
skips are only missing if no later section prints them.

snapshot A, B, C, D; output B, A, C, D: OK
