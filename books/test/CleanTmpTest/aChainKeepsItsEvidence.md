# A -> B -> C with C failing: A, which B's value points into, keeps its state

Dependents count transitively: re-running C stops at B (its .bin is kept),
so A must still be there for B's value to mean anything.

chainA: OK
chainB: OK
chainC: FAIL
[OK] premise: C failed
[OK] A keeps its .tmp
[OK] A keeps its .bin
[OK] B keeps its .bin
