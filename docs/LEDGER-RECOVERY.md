# Paid-writer ledger recovery

## Recover an unsettled paid request

When `writer.monthly-budget-usd` is positive, the ledger records a pending request before the provider call and clears
it only when settlement can be saved. If the server stops in the middle of a call, the first budget or status
check after a full restart counts the saved maximum once, in the original month. It logs the amount and checks
the remaining budget before another paid call. A reload cannot settle a call in progress. The amount uses the
same one-reply estimate as a timeout, rounded up to a millionth of a dollar. Provider tokenization, extra
completions or model fallbacks can change the actual bill. Use a provider spending limit for a hard cap.

An unknown price, an older marker without an amount or an unreadable file still blocks paid calls. So does a ledger
month in the future, for example after a wrong server clock: correct the clock first, compare the amount with the
provider's billing records, then set `month` to the current month.
Automatic recovery also requires a readable JVM start time later than the saved one. If you see an
unrecorded charge after a failed write, reconcile it before restarting. Masthead otherwise uses the saved maximum,
which can exceed the actual charge. A zero budget disables accounting and cannot repair the ledger.

1. Stop or disable paid writer activity and back up `plugins/Masthead/data/spend.json`.
2. Check the provider's request/billing records and the plugin's `unrecorded cost $...` log, if present. Determine the
   charge for the pending request; do not assume a timeout means that the provider did no billable work.
3. Add any missing charge to the ledger month's `usd`, then remove `pending`, `maxUsd`, `serverStart` and `free` if present.
   Remove all four fields even if you downgraded to 1.1.3. Preserve valid JSON and the existing month. If the pending request is from an older month, reconcile that month
   first; the next successful budget check can roll the ledger forward.
4. Resume the writer. The ledger is read on each call, so a restart is not required solely for a repaired ledger.

This protocol handles ordinary persistence failures and pending state across restarts. It does not promise fsync-level
power-loss durability or coordinate multiple processes sharing one ledger. The edition lock serializes this plugin's
writer calls. Provider billing records remain authoritative, and provider-side limits are still recommended.
