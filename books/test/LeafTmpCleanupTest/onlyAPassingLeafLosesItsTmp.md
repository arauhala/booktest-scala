# A passing leaf's .tmp is removed; the rest are kept

Each case writes `work/scratch.txt` into its `.tmp`. After the second run:
a passing case nothing depends on has no `.tmp`; a FAIL, a DIFF and a producer
whose consumer reads its file keep theirs.


| case     | state | .tmp kept | 
| -------- | ----- | --------- | 
| leafOk   | OK    | false     | 
| leafFail | FAIL  | true      | 
| leafDiff | DIFF  | true      | 
| producer | OK    | true      | 
| consumer | OK    | false     | 

[OK] premise: leafOk passed OK
[OK] premise: leafFail failed
[OK] premise: leafDiff differed
[OK] the passing leaf's .tmp is gone
[OK] the failing case keeps its .tmp
[OK] the differing case keeps its .tmp
[OK] the producer keeps its .tmp
[OK] the consumer passed, reading the producer's file
[OK] the consumer, itself a passing leaf, loses its .tmp
