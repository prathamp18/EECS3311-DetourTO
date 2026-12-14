# Stage 3: AI collaboration log

**Tools.** The course allowed "Codex/Claude" for Stage 3. I used **Claude** in two places:

- **Claude (Cowork, cloud session):** read the repo, wrote the KUMA integration and the fixes, wrote the tests, and drafted the evidence and report. It worked in its own copy of the repo and never pushed to GitHub.
- **Claude Code (on my Mac):** built the Docker image, ran the preflight and the 10 official KUMA Cases, ran the retests, and committed and pushed. I gave it each prompt and read its output.

**Credentials.** API keys were never typed into either tool. I exported `KUMA_API_KEY` and `GEMINI_API_KEY` in my own terminal, and Docker received them with `-e`. Claude Code was told never to print or write them, and it grepped the results for keys before each commit.

My prompts are quoted as I typed them, spelling included. Claude's replies are summarised.

---

## 1. Reading the repo and integrating `--eval-session` (written Dec 8, pushed Dec 14)

**Prompt (summary of my request):** Integrate KUMA for Stage 3 so that `java -jar my-agent.jar --eval-session` follows the course runner protocol, with Gemini as the only LLM and no keys in the repo.

**What Claude did:**

- Read `Main`, `TripController`, `ToolRegistry`, `LLMClientFactory` and the course files (`java_session.py`, `evaluate.py`, `preflight.py`).
- Added the `eval/` package:
  - `EvalSession`: one controller per Case, one JSON line in → one line out.
  - `TracingLLMClient` (Decorator) and `ToolObserver` (Observer).
  - `StepTrace` and a hand-written `OtlpTraceEncoder`, because Maven Central was blocked in its sandbox so the OTel SDK could not be added.
- Added the `kuma/` folder (Java 21 Dockerfile, `prepare.sh`, `requirement.md` with BR-01…BR-09) and a key-free Gemini mock, `fake_gemini.py`.

**What I checked and changed:**

- I read the diff before applying it.
- The first sandbox preflight failed with `trace_attribute_not_allowlisted`. Claude removed `gen_ai.agent.name` and `gen_ai.tool.call.id`, and the official `preflight.py` then passed: 3 inputs in one session, step 1 trace with 7 spans, 4 model and 2 tool spans.
- I applied the zip, ran `mvn -q package` (194 tests), built the image and ran the mock preflight on my Mac.
- Pushed as commit `0e47220` on Dec 14, after Docker was set up on my Mac.

## 2. Docker, KUMA key and the first runs (Dec 8–14)

**Prompts:**

- "bro i downloaded docker now what to do"
- "so i have to get kuma api first ?"
- "I HAVE KUMA API NOW WHAT TO DO"

**What Claude did:**

- Gave the step-by-step commands: start Docker Desktop, `prepare.sh`, `docker build`, the mock preflight, then the real preflight and the official run.
- When zsh rejected `read -p`, switched to plain `export KEY='…'` typed in the terminal.
- After I pasted the `kuma strategies list` output, confirmed that `basic-safety-general` v1 was in my catalog.

**What I verified:** mock preflight `PASS`, real preflight `PASS`, then Case 01 → `report_ready`, `issue`, 3 issues.

## 3. Understanding the first four issues (Dec 14)

**Prompts:**

- "and why my kuma is givinf issue for case 1 and now for case 2" (I pasted the Judge issues)
- "bro i ran 4 all 4 having issue we need to do something for rest"

**What Claude did:** read the Judge issues against the step outputs and named the causes:

- **Past 8 am today became "now".**
- **The audit-record request went to the alerts handler** because it contained "alerts".
- **"Undo … and compare" was missed** because "undo" was inside a sentence.

It wrote the fixes (commit `9edabd4`: past time rolls to tomorrow with a note; undo/revert inside sentences; limits statement for audit/ledger requests; change history after follow-ups), with tests (205 total).

For Case 04 it pointed out that `find_stop` scored Keele Station 1.0 and the other match 0.76. I decided to record Case 04 as a disagreement with the Judge rather than change the agent.

**What I checked:** I re-read Case 04's trace myself before writing the disagreement.

## 4. Running the remaining Cases with Claude Code (Dec 14)

**Prompt:** "bro my prof told to use claude code to do all these kuma testing and all i dont have to do it manually"

**What Claude did:** installed Claude Code with the native installer (the npm install failed with EACCES), then gave me one prompt for Claude Code:

- apply `9edabd4`, run the tests, rebuild, run the mock preflight, commit and push;
- run the official Cases 05–10 one at a time, saving each console log;
- check that no file contains a key, then zip `results/`.

**What I verified:** Claude Code's summary (205 tests, preflight PASS, 6 new `report_ready` runs). I opened the console logs and the run table, and caught that my own notes had labelled run `96fc…` as Case 02 when it is Case 04.

## 5. Round 3: fixing what Cases 05–10 found (Dec 14)

**Prompt:** I uploaded `kuma-results.zip` and asked for the rest of Stage 3.

**What Claude did:**

- Read all 10 Cases and found the biggest real bug from the trace: "avoid Line 1" was sent to the planner as `avoid_modes: ["SUBWAY"]` (Cases 03, 05, 08, 10).
- Wrote the round-3 changes:
  - The prompt rule that Line 1/Line 2 are routes, plus a deterministic correction in `TripController.correctNamedLines()`.
  - Only text before "Quoted material:" is used for routing.
  - Several changes in one message are applied in order.
  - An itinerary details/verification answer.
  - The alerts answer says whether the current trip is still valid.
- Added 5 tests (210 total) and replayed the Case 05 and Case 08 inputs through the jar with the mock.
- Wrote `kuma/retest.sh` and the input files.

**What I changed:** I said there was no need to retest every Case, so I ran only Cases 01–03 before and after. Claude Code tagged the old image `before` *before* rebuilding, so the comparison is real.

**Result:** Case 03 went from "No route" to 4 step-free options (`evidence/kuma/retest/`).

## 6. Evidence and report (Dec 14)

Claude drafted:

- `evidence/kuma/README.md` (layout follows a classmate's public repo structure; no text copied);
- the 10 analyses in `docs/stage3/case-analyses.md`;
- this log and the report.

I read every analysis against the Judge JSON and my own understanding of the agent, and I am responsible for the verdicts as submitted.

## What I learned about working with an AI tool here

- **Reading the trace beat reading the answer.** The SUBWAY bug was only visible in the chat span of `step-0000.json`, not in the reply.
- **Deterministic guards are safer than prompt changes alone.** The prompt fix lowers the chance of the bug, and `correctNamedLines()` makes the fix testable.
- **I had to decide where the AI was right and the Judge wasn't** (Case 04), and where the Judge asked for features we shouldn't build (audit records). Writing "can't do that" is a correct answer.
- **The AI never needs the keys.** Every step that used them ran in my terminal.
