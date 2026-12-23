# --clean-tmp: what is left after a run


| case        | state | .tmp  | .bin  | .log  | 
| ----------- | ----- | ----- | ----- | ----- | 
| producer    | OK    | false | false | false | 
| consumer    | OK    | false | true  | false | 
| badProducer | OK    | true  | true  | true  | 
| badConsumer | FAIL  | false | false | true  | 
| leaf        | OK    | false | true  | false | 
| resInput    | OK    | false | false | false | 
| resConsumer | OK    | false | true  | false | 

[OK] premise: the consumer passed, reading its producer's state
[OK] premise: the bad consumer failed
[OK] the producer's .tmp is gone
[OK] the producer's .bin is gone, so a later run re-runs it
[OK] the passing leaf's log is gone
[OK] the passing consumer's log is gone
[OK] a live resource's input is gone once the resource is closed
[OK] the failing consumer keeps its log
[OK] the failing consumer's producer keeps its .tmp
[OK] the failing consumer's producer keeps its .bin
[OK] the failing consumer's producer keeps its log
[OK] the passing producer's log is gone
