# Cases skipped by -c or the result cache keep their last warnings

They do not run, so they cannot re-raise them. The report carries them
forward, marked as not re-checked, instead of reporting zero.

continue: 4 warnings in the report, 4 marked stale
[OK] continue: all four warnings are still reported
[OK] continue: all four are marked stale
[OK] continue: warnings.md says they were not re-checked
cache: 4 warnings in the report, 4 marked stale
[OK] cache: all four warnings are still reported
[OK] cache: all four are marked stale
[OK] cache: warnings.md says they were not re-checked
