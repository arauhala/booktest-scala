# A .tmp that cannot be removed leaves the case OK and the run going

Cleanup is housekeeping: if removing the `.tmp` throws, the case keeps its
verdict and the next case still runs. The undeletable `.tmp` is just kept.

stuck: OK, after: OK
[OK] premise: the .tmp really could not be removed
[OK] the case whose cleanup failed is still OK
[OK] the next case still ran and passed
