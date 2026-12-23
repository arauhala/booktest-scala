# Without --clean-tmp: producers and logs are kept, as before


| case        | state | .tmp  | .bin  | .log | 
| ----------- | ----- | ----- | ----- | ---- | 
| producer    | OK    | true  | true  | true | 
| consumer    | OK    | false | true  | true | 
| badProducer | OK    | true  | true  | true | 
| badConsumer | FAIL  | false | false | true | 
| leaf        | OK    | false | true  | true | 
| resInput    | OK    | true  | true  | true | 
| resConsumer | OK    | false | true  | true | 

[OK] the producer keeps its .tmp
[OK] the producer keeps its .bin
[OK] the passing leaf keeps its log
[OK] the passing leaf's .tmp is gone (the default since 0.4.16)
