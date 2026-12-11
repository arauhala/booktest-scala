# A heading right after a line without a newline: unchanged output is OK

`t("value: 1")` or `i("took 1 ms")` with no newline, then a heading. The partial
line is still consuming its snapshot line when the heading starts, so that
line is not missing.

infoPartialLine: OK
testedPartialLine: OK
