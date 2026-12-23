# --verify-cache on a full disk: refused cases are not stale cache entries

A case the floor refused did not run, so it says nothing about its cache
entry: the entry stays, and no key is blamed.

[OK] the refused cases FAIL with the disk budget reason
[OK] no cache key is blamed
[OK] the cache entries survive (a later --require-cache run passes)
