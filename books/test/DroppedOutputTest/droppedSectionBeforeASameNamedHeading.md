# A section dropped before another section with the same heading: DIFF

Snapshot A, B, B; output A plus an info line, then B. The info line puts
the cursor on the first B heading, which the separator then consumes, so the
heading's seek lands on the second B.

verdict: DIFF
report names the dropped check: true
