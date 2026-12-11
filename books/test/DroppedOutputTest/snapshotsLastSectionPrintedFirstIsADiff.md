# Pinned: printing the snapshot's last section first is DIFF

A heading's seek wraps around only while the cursor is inside the snapshot.
Once the last section has been printed, the cursor is at the end and later
headings cannot be found. Same as before dropped output was checked.

snapshot A, B, C, D; output D, A, B, C: DIFF
