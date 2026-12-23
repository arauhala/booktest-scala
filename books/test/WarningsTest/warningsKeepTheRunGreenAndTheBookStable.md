# A warning never fails a case and never changes its book

The fast run is accepted; the slow run fires every warning. Every case is
still OK: a threshold helper writes the same number of lines either way,
and `warn` writes nothing into the book.


| case       | state | warnings | 
| ---------- | ----- | -------- | 
| freeform   | OK    | 1        | 
| latency    | OK    | 2        | 
| quiet      | OK    | 0        | 
| throughput | OK    | 1        | 

[OK] the run succeeded
[OK] every case is OK
[OK] the quiet case has no warnings
[OK] warn wrote nothing into the book
