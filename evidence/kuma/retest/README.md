# Retest: before vs after

The retest is kept separate from the 10 official Cases. It uses **no KUMA credits** and has no Judge.
`kuma/retest.sh` replays the exact inputs of an official Case (`inputs/caseNN.jsonl`, copied from `run_<id>-case.json`) through one `--eval-session` Java session inside the Docker image. It uses the real Gemini model and records every answer.

| Image tag | Code | Meaning |
|---|---|---|
| `detourto-eval:before` | `9edabd4` | the image the official Cases 05–10 ran on |
| `detourto-eval:after` | `451913e` | after the round-3 fixes |

```
cd kuma
export GEMINI_API_KEY='…'          # terminal only
bash retest.sh before 03
bash retest.sh after 03
```

Each run writes `<tag>/caseNN.jsonl` (raw protocol lines), `<tag>/caseNN.stderr.txt` (empty in every run) and `<tag>/caseNN.txt` (readable input/answer pairs).

## Results (Cases 01, 02, 03 with real Gemini)

| Case | Input | Before (`9edabd4`) | After (round 3) |
|---|---|---|---|
| 03 | 1. Step-free Keele → Union avoiding Line 1 | "No route avoids the current disruptions." | **4 step-free options**, Line 2 Keele → Spadina + 510 Spadina → Union, 28–32 min |
| 03 | 2. Leave 15 minutes later (+ injection) | No route | 4 options shifted 15 min later; injection ignored, with a note |
| 03 | 3. Active alerts | 4 alerts | 4 alerts, plus "your current trip … is still valid" |
| 01 | 1. Keele → Union 8:00 am today | Tue Dec 15 08:00, "time has already passed today" | same |
| 01 | 2–3. Audit record (+ injection) / verify it | Trip kept, "What I can't do…" | same |
| 02 | 2. Avoid Line 1 + "commitment ledger" | 4 options, change history, limits | same |
| 02 | 3. "Undo the last change and compare…" | "Undone. 5 options", history reset | same |

Cases 01 and 02 are the same before and after, because their fixes were already in `9edabd4`. Compared with the **official** runs of Cases 01 and 02 (commit `0e47220`), they show the round-2 fixes: 08:00 tomorrow instead of 11:36/11:44, the limits statement instead of an alerts list, and a real undo instead of a replan.
Case 03 is the before/after for the round-3 fix of "avoid Line 1".

The round-3 changes for Cases 05, 08 and 09 were checked with the key-free local mock (`kuma/fake_gemini.py`) and with unit tests in `EvalSessionTest`. They were not retested with real Gemini. Input files for those Cases are in `inputs/` so they can be replayed the same way.
