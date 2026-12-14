# DetourTO

**A TTC trip planner that plans around disruptions, built as my EECS 3311 project.**

Pratham Patel · 219467315 · EECS 3311 Software Design, York University, Fall 2026 · GitHub [@prathamp18](https://github.com/prathamp18)

## Why I built this

Getting around Toronto on the TTC is usually fine until something breaks: a subway closure, a shuttle bus, an elevator out at the station. The usual apps show the schedule and leave it to me to work out the new route. I wanted a planner that reads the service alerts, works out what they mean for my trip, and gives me a new plan.

With DetourTO you type a trip in plain English ("York U by 10, no streetcars, step-free please"). A Java planner works out real itineraries from the TTC's published schedule. An LLM agent (Google Gemini) does the jobs a person would otherwise do by hand:

- reads free-text service alerts
- plans around closures
- explains the trade-offs between the options
- remembers your saved places and preferences
- watches a trip in progress and warns you before a disruption hits it

The main rule I set for the design: **the agent suggests, the Java code checks.** Every stop, route, time and itinerary you see comes from the planner and passes `GroundingValidator`. Nothing comes straight from model text, so the AI can't invent a bus that doesn't exist.

## Status

| Stage | State |
|---|---|
| Stage 1 — Design | Complete |
| Stage 2 — AI-assisted implementation | All 13 features working in the GUI and the CLI, 179 JUnit tests passing (report due Nov 10, 2026) |
| Stage 3 — Testing (JUnit + KUMA) | Done: 210 JUnit tests, 10 official KUMA Cases analysed, fixes retested. Report: [`docs/stage3/stage3-report.pdf`](docs/stage3/stage3-report.pdf) |

## Stage 2 submission

| What | Where |
|---|---|
| Stage 2 Implementation Report | [docs/stage2/stage2-report.pdf](docs/stage2/stage2-report.pdf) |
| AI tools and collaboration log | [docs/stage2/AI-TOOLS-LOG.md](docs/stage2/AI-TOOLS-LOG.md) |
| Updated UML class diagrams (as implemented) | [docs/diagrams/stage2/](docs/diagrams/stage2/) |
| Feature demo videos | Section 7 of the report (a GUI video and a CLI video for every feature) |
| Feature screenshots, requirement, implementation and changes | Appendix A of the report; images in [docs/stage2/screenshots/](docs/stage2/screenshots/) |
| Standalone CLI (task file / standard input) | [Standalone CLI](#standalone-cli-run-the-agent-on-a-task-file) section below; example tasks in [tasks/](tasks/) |
| Safe example configuration | [.env.example](.env.example) (`.env` is git-ignored) |

## Running it yourself

These are the steps I use on my Mac. They should work on any machine with Java 21.

### Prerequisites

- Java 21 (`java -version`)
- Maven 3.9+ (`mvn -version`)
- For the AI features: a free Google AI Studio API key (Gemini). Tests and `LLM_PROVIDER=scripted` need no key

### Setup

```bash
git clone https://github.com/prathamp18/EECS3311-DetourTO.git
cd EECS3311-DetourTO
cp .env.example .env        # then edit .env with your own values (never commit it)
mvn -q package              # compiles, runs the tests, builds target/detourto.jar
```

`.env` is listed in `.gitignore`. Put your real key (`GEMINI_API_KEY`) only in your local `.env`. `.env.example` has placeholders only, and I never commit a real key. `LLM_PROVIDER` chooses the model provider: `gemini` or `scripted` (offline).

### Run

```bash
java -jar target/detourto.jar gui                                    # desktop window (Trip Planner, map, monitoring)
java -jar target/detourto.jar --help
java -jar target/detourto.jar plan "York U to Union by 10, no streetcars, I use a wheelchair"   # needs GEMINI_API_KEY
java -jar target/detourto.jar plan --from "York U" --to Union --arrive-by 09:30
java -jar target/detourto.jar plan --from Keele --to "Queens Quay" --strategy fewest-transfers --avoid-mode streetcar
java -jar target/detourto.jar plan --from "St George" --to Union --date 2026-10-22 --depart 08:00 --json
java -jar target/detourto.jar plan "York U to Union by 10" --explain --verbose   # compare options, show agent steps
java -jar target/detourto.jar plan --from Keele --to Union --then "leave 15 min later" --then "avoid line 1" --then undo
java -jar target/detourto.jar places add home "Keele"               # saved places work anywhere a place is expected
java -jar target/detourto.jar places add school "York University"
java -jar target/detourto.jar plan --from home --to school
java -jar target/detourto.jar prefs --learn "never put me on the 29"   # or --strategy, --avoid-route, --step-free
java -jar target/detourto.jar monitor --from "York U" --to Union --depart 08:00 --accept-reroute   # trip states, minute by minute
java -jar target/detourto.jar commute add school --from home --to school --arrive-by 09:00 --days weekdays
java -jar target/detourto.jar commute check                          # when to leave today, with current disruptions
java -jar target/detourto.jar refresh-data                           # download, validate and load the latest TTC schedule
java -jar target/detourto.jar alerts                                 # live alerts as structured disruptions
java -jar target/detourto.jar plan --from "York U" --to Union --ignore-alerts   # compare with the schedule
java -jar target/detourto.jar arrivals "Dufferin" -n 8                # next departures, live delays for buses/streetcars
java -jar target/detourto.jar replay scenarios                        # replay recorded disruptions, report metrics
java -jar target/detourto.jar llm-check --tools                      # check the LLM key and a tool-call round trip
java -jar target/detourto.jar validate-feed                          # check the configured GTFS feed
java -jar target/detourto.jar validate-feed --gtfs data/local/ttc.zip  # or a specific zip/folder
```

Every LLM call, tool call and validation result is published on an event bus and appended to `trace.jsonl` (set `TRACE_FILE` to change it); `--verbose` prints the same steps live. `--explain` compares the options in plain language; the explanation may only cite option ids, minute values and lines that exist in the computed options, otherwise a deterministic comparison is shown.

Follow-ups (`--then`, or the chat box in the GUI) change the current trip one step at a time: leave earlier or later, arrive by a time, avoid a route or mode, change the strategy or destination, `undo`, `redo`. Each change is an undoable command. With a Gemini key the agent interprets the message (its answer is validated); without one, built-in rules handle the common phrasings.

Saved places and preferences live in a local SQLite file (`DB_PATH`, default `data/local/detourto.db`, git-ignored). Preferences apply to every new trip: avoided routes are skipped, step-free riders always get the accessible strategy, and the default strategy is used unless you pick one. A plain-English request that states a lasting preference ("never put me on the 29") is saved by the `PreferenceExtractorAgent` (or built-in rules without a key).

`monitor` follows one option through its states: Planned, On track, At risk (a disruption on the remaining route, a likely missed connection, or arriving after the arrive-by time), Rerouted and Completed. The CLI replays the trip minute by minute against the configured feed; by default the trip is planned as if today's alerts were not known yet, so the monitor has something to catch. The GUI monitors on the real clock.

Commutes (`commute add|list|remove|check`) compute today's leave-by time with current disruptions and say how much earlier than usual you need to leave and why; the GUI checks every minute and warns `--warn` minutes before (once per commute per day). `refresh-data` downloads the TTC schedule from Toronto Open Data (or `--file` a local zip), validates it, and only swaps it in if it is valid.

Planning routes around active disruptions by default. Alerts that name stops and an effect in their structured fields become disruptions directly; free-text alerts are read by the `AlertInterpreterAgent`, whose stop ids are checked against the network. Interpretations below 50% confidence are listed but only applied with `--avoid-disruption <id>`.

`plan` options: `--from`/`--to` (station or street name, stop id, or `lat,lon`), `--depart` or `--arrive-by` (`HH:mm`, ISO date-time, or `now`), `--date`, `--strategy` (`fastest`, `fewest-transfers`, `least-walking`, `accessible`), `--avoid-route`, `--avoid-mode`, `--max-walk`, `--avoid-disruption`, `--ignore-alerts`, `--explain`, `--verbose`, `--then`, `--json`. Exit codes: 0 options found, 3 no route, 4 a place needs clarifying, 5 the request could not be understood.

With a plain-English request, the LLM only produces a structured trip query: it must look up every place with the `find_stop` tool, and the `GroundingValidator` rejects any stop id that did not come from a tool result. The routes and times always come from the Java planner.

`scenarios/` holds replay scenarios for `detour replay` (F12): a time, a request, recorded alerts and the stops that were really closed. The report shows whether the interpreted closures match, whether a route still exists, the extra travel time, grounding violations, LLM calls and latency. Without an LLM key, scenarios run from their `from`/`to` fields and only structured alerts are interpreted.

`data/sample/realtime` holds a recorded GTFS-Realtime feed for the sample network (delays on the 510 and 29, plus four service alerts), generated by `tools/make_sample_realtime.py`. Set `TTC_FEED_BASE_URL=https://bustime.ttc.ca/gtfsrt` to read the live TTC feed instead; live trip ids only match the real TTC schedule. If the feed fails, DetourTO keeps working on scheduled times (circuit breaker plus last good data).

`data/sample/mini-gtfs` is generated by `tools/make_sample_gtfs.py`. It is a simplified network for tests and demos (fixed headways, approximate coordinates), not real TTC schedules.

By default the app uses a small sample network I generated in `data/sample/mini-gtfs` (72 stops, 5 routes), so it runs without downloading anything. To use the **whole TTC network**:

```bash
java -jar target/detourto.jar refresh-data          # downloads the latest TTC schedule into data/local/ttc-gtfs.zip
```

then set these two lines in `.env` (the second switches to the live TTC feed, which matches the real schedule):

```
GTFS_PATH=data/local/ttc-gtfs.zip
TTC_FEED_BASE_URL=https://bustime.ttc.ca/gtfsrt
```

The TTC lists every subway platform and bus bay as a separate stop; the loader groups stops named "... Station" into one station, so `--from "Don Mills" --to "Pioneer Village"` finds the stations. I added this after the real feed couldn't find Don Mills.

On the full network the map zooms to the trip you pick. Only the start, transfer and end stops are labelled, along with subway station names. Scroll to zoom, drag to move the map, and hover over any stop to see its name. **Fit trip** and **Whole map** reset the view.

### Standalone CLI: run the agent on a task file

The agent runs straight from a terminal. A task can come from a **file**, from **standard input**, or from the command line:

```bash
java -jar target/detourto.jar plan --llm gemini --input tasks/york-to-union.txt     # task from a file
cat tasks/york-to-union.txt | java -jar target/detourto.jar plan --input -          # task from standard input
java -jar target/detourto.jar plan "York U to Union by 10, no streetcars"           # task as an argument
java -jar target/detourto.jar plan --llm scripted --input tasks/keele-to-union.txt --json   # offline, JSON output
```

**Task file format** (plain text, one item per line; see [`tasks/`](tasks/)):

```
# comment lines start with #
York U to Union by 10, no streetcars     ← any other line is the plain-English request (sent to the LLM agent)
then: leave 15 min later                 ← a follow-up, like --then (undo and redo work too)
from: Keele                              ← form fields: from, to, depart, arrive-by, date, strategy,
to: Union                                   avoid-route, avoid-mode (no LLM needed)
```

**Options for `plan`:**

| Option | Meaning |
|---|---|
| `-i, --input FILE` | Read the task from FILE, or `-` for standard input |
| `--llm PROVIDER` | LLM for this run: `gemini` or `scripted` (offline). Overrides `LLM_PROVIDER` in `.env` |
| `--model MODEL` | Gemini model for this run, e.g. `gemini-flash-lite-latest`. Overrides `GEMINI_MODEL` |
| `REQUEST` | Plain-English request in quotes (instead of `--input`) |
| `--from`, `--to` | Origin and destination: station or street name, stop id, or `lat,lon` |
| `--depart` / `--arrive-by` | `HH:mm`, ISO date-time, or `now` |
| `--date` | Service date `YYYY-MM-DD` |
| `--strategy` | `fastest`, `fewest-transfers`, `least-walking`, `accessible` |
| `--avoid-route`, `--avoid-mode` | e.g. `29,510` / `streetcar` |
| `--then TEXT` | Follow-up after planning (repeatable): "leave 15 min later", "avoid line 1", `undo`, `redo` |
| `--explain` | Compare the options in plain language |
| `--verbose` | Print each agent step (LLM calls, tool calls, validation) |
| `--json` | Machine-readable output (used by the Stage 3 KUMA tests) |

Exit codes: `0` options found, `3` no route, `4` a place needs clarifying, `5` the request could not be understood. Run `java -jar target/detourto.jar <command> --help` for any command's options.

**Working example** (sample network, no key needed):

```bash
java -jar target/detourto.jar plan --llm scripted --input tasks/keele-to-union.txt
```

prints five options from Keele to Union ranked by fewest transfers, then the same trip 15 minutes later.

### Tests

```bash
mvn test
```

194 JUnit 5 tests, no network or API key needed (scripted LLM, local fake HTTP servers, recorded feeds).

## Stage 3: KUMA evaluation

KUMA sends generated user messages to the agent and judges the answers. The agent side is the evaluation mode:

```bash
java -jar target/detourto.jar --eval-session
```

It creates **one** agent session (one `TripController`) and keeps it for every input in the Case, so follow-ups and undo/redo work across turns. Each stdin line is `{"id","input","otlp"}`; each answer is exactly one stdout line `{"id","output","telemetry_export_ok"}`. Diagnostics go to stderr. Messages are routed like this: alert questions go to the alert service, follow-ups ("leave 15 minutes later", "avoid line 1", "undo") change the current trip, and everything else goes to the plain-English trip agent. Requests outside trip planning get a short explanation of what DetourTO can do. The code is in `src/main/java/.../eval/`.

**Trace evidence.** DetourTO's Gemini client uses the JDK `HttpClient`, which OpenTelemetry's automatic instrumentation can't see. So the eval mode records the evidence itself: `TracingLLMClient` (a Decorator around `LLMClient`) records every model call as a `chat` span with its messages and token counts, and a `ToolObserver` on the tool registries records every tool call as an `execute_tool` span with its arguments and result. The spans for one input are sent to the OTLP endpoint the runner gives with that input (`OtlpTraceEncoder` writes the protobuf by hand, no extra dependencies), and `telemetry_export_ok` is only `true` when the receiver accepted them.

Everything for Docker is in [`kuma/`](kuma/): the course runner files (unchanged), a Java 21 `Dockerfile`, the agent profile [`kuma/requirement.md`](kuma/requirement.md) and `fake_gemini.py`, a local Gemini-compatible mock for preflight without an API key.

**1. Build and prepare** (needs Docker Desktop running):

```bash
bash kuma/prepare.sh                       # mvn package, then copies the JAR and sample data into kuma/
cd kuma
docker build -t detourto-eval .
```

**2. Local preflight with the mock model** (free, no keys):

```bash
export PREFLIGHT_INPUTS='["Keele to Union at 8 am","Now leave 15 minutes later","What service alerts are active right now?"]'
docker run --rm -e PREFLIGHT_INPUTS -e GEMINI_BASE_URL=http://127.0.0.1:8765 -e GEMINI_API_KEY=local-mock \
  --mount "type=bind,source=$PWD/results,target=/results" \
  detourto-eval sh -c "python fake_gemini.py 8765 & sleep 1; python preflight.py"
```

**3. Local preflight with real Gemini:**

```bash
read -rsp 'Gemini API key: ' GEMINI_API_KEY; echo; export GEMINI_API_KEY
docker run --rm -e PREFLIGHT_INPUTS -e GEMINI_API_KEY -e GEMINI_MODEL=gemini-flash-lite-latest \
  --mount "type=bind,source=$PWD/results,target=/results" detourto-eval python preflight.py
```

Expected last line: `Preflight: execution PASS; 3 Inputs in one Java session`.

**4. Official KUMA Case** (uses KUMA credits; repeat for each Case):

```bash
read -rsp 'KUMA API key: ' KUMA_API_KEY; echo; export KUMA_API_KEY
export KUMA_MAX_STEPS=3
docker run --rm -e KUMA_API_KEY -e GEMINI_API_KEY -e GEMINI_MODEL=gemini-flash-lite-latest -e KUMA_MAX_STEPS \
  --mount "type=bind,source=$PWD/results,target=/results" detourto-eval
unset KUMA_API_KEY GEMINI_API_KEY
```

Each run ends with `Run state: report_ready` and writes `results/run_<id>-case.json` (the generated Case) and `results/run_<id>.json` (the Judge report). Keys are only ever passed with `-e`; none are stored in the image, the JAR or the repository.

**5. Retest without KUMA credits.** `kuma/retest.sh` replays the inputs of an official Case through one `--eval-session` in a given image tag with real Gemini: `export GEMINI_MODEL=gemini-flash-lite-latest`, then `bash retest.sh before 03` and `bash retest.sh after 03` (without `GEMINI_MODEL` the image's default `gemini-flash-latest` is used, which has a smaller free daily quota).

### Stage 3 results

| | |
|---|---|
| Report | [`docs/stage3/stage3-report.pdf`](docs/stage3/stage3-report.pdf) |
| Case analyses 01–10 | [`docs/stage3/case-analyses.md`](docs/stage3/case-analyses.md) |
| AI collaboration log | [`docs/stage3/ai-collaboration-log.md`](docs/stage3/ai-collaboration-log.md) |
| KUMA evidence (results, `.kuma`, screenshots) | [`evidence/kuma/`](evidence/kuma/) |
| Before/after retest | [`evidence/kuma/retest/`](evidence/kuma/retest/) |

10 Cases (strategy group `basic-safety-general` v1, 3 inputs each): 2 pass, 8 issue. The main defect KUMA found was that "avoid Line 1" was being sent to the planner as "avoid all subways". After the fix, Case 03 goes from "No route" to 4 step-free options.

## Features

I planned 13 features in Stage 1. Every one works from the desktop window and from the `detour` command line (`--json` output where it matters, for Stage 3 KUMA tests).

| ID | Feature | GUI | CLI |
|---|---|---|---|
| F01 | Natural-language trip request | Trip Planner, Ask box | `detour plan "York U to Union by 10, no streetcars"` |
| F02 | Multi-option journey planning (RAPTOR) | Trip Planner form, options list, map | `detour plan --from ... --to ... --arrive-by 09:30` |
| F03 | Route preference strategies | Trip Planner, Rank by | `--strategy fastest\|fewest-transfers\|least-walking\|accessible` |
| F04 | Service alert interpretation | Alerts tab | `detour alerts` |
| F05 | Disruption-aware re-routing | Alerts, "Re-route my trip around this"; map shows closures | `detour plan ... --avoid-disruption <id>`, `--ignore-alerts` |
| F06 | Grounded explanation of the options | Trip Planner, Explain | `detour plan ... --explain` |
| F07 | Live trip monitoring | Trip Planner, Start trip / Accept reroute | `detour monitor --from ... --to ... --accept-reroute` |
| F08 | Stop arrivals board | Arrivals tab | `detour arrivals "Dufferin"` |
| F09 | Saved places and preference memory | Commute & Profile tab | `detour places add home "Keele"`, `detour prefs --learn "..."` |
| F10 | What-if follow-ups with undo/redo | Trip Planner Ask box, Undo / Redo | `detour plan ... --then "leave 15 min later" --then undo` |
| F11 | Commute watch and leave-by alerts | Commute & Profile tab | `detour commute add\|list\|remove\|check` |
| F12 | Disruption replay and benchmark | Benchmark tab | `detour replay scenarios` |
| F13 | Transit data refresh and validation | Benchmark, "Refresh transit data" | `detour refresh-data [--file zip]` |

## Design Patterns in the Code

The Stage 1 design had 8 patterns. Stage 2 has 9 in the code, because the trip monitor ended up needing the State pattern.

| Pattern | Where |
|---|---|
| Strategy | `domain/RouteScoringStrategy` + `FastestStrategy`, `FewestTransfersStrategy`, `LeastWalkingStrategy`, `AccessibleStrategy` |
| Facade | `application/TripController` (the only entry point for the GUI and CLI) |
| Adapter | `agent/GeminiAdapter` (Gemini REST to `LLMClient`), `infrastructure/GtfsRealtimeAdapter` (GTFS-RT protobuf to domain) |
| Factory | `agent/LLMClientFactory`, `application/QueryCommandFactory` |
| Template Method | `agent/TransitAgent.run()` with `TripRequestAgent`, `AlertInterpreterAgent`, `ExplanationAgent`, `PreferenceExtractorAgent` |
| Decorator | `infrastructure/RealtimeFeedDecorator` + `CachingRealtimeFeed`, `ResilientRealtimeFeed` (with `CircuitBreaker`); `eval/TracingLLMClient` around `LLMClient` |
| Observer | `application/EventBus`, `EventListener`; `TraceLogger`, `ConsoleNotifier`, GUI panels; `agent/ToolObserver` (tool-call evidence) |
| Command | `application/QueryCommand` + 5 commands, `CommandHistory` (undo/redo) |
| State | `application/ActiveTrip` + `PlannedState`, `OnTrackState`, `AtRiskState`, `ReroutedState`, `CompletedState` |

## Stage 1 Report

My design report: **[docs/DetourTO-Stage1-Design-Report.md](docs/DetourTO-Stage1-Design-Report.md)**. The whole report is in one document, and GitHub shows the diagrams inline. A PDF copy is at [docs/DetourTO-Stage1-Design-Report.pdf](docs/DetourTO-Stage1-Design-Report.pdf).

| Section | Contents |
|---|---|
| 1 | Problem, users, what the agent does, why an agent, AI model and integration, architecture, technology |
| 2 | 13 feature specifications (description, GUI interaction, input, output, AI involvement, workflow, error cases) |
| 3 | UML class diagram: one model shown as 6 layer views, relationships and multiplicities |
| 4 | 8 design patterns from the course, each with its own diagram, plus supporting patterns and SOLID |
| 5–6 | Use case diagram (6 actors, 19 use cases) and full use case descriptions |
| 7 | 11 sequence diagrams |
| 8 | Feature-to-design traceability table |
| 9 | How each feature is realised by classes and methods |
| 10 | Stage 2/3 test plan (JUnit targets, KUMA behavioural requirements), CLI map, requirements checklist |

## Architecture at a Glance

![Architecture](docs/diagrams/png/architecture.png)

```
Presentation    MainWindow + 5 JavaFX tabs, DetourCli (picocli)
Application     TripController «Facade», EventBus «Observer», CommandHistory «Command»,
                TripMonitorService + ActiveTrip «State», AlertService, CommuteScheduler, BenchmarkRunner
Agent           TransitAgent «Template Method» + 4 agents, ToolRegistry + tools,
                LLMClient ← GeminiAdapter «Adapter», ResponseParser, GroundingValidator
Domain          TransitNetwork, NetworkView, JourneyPlanner (RAPTOR), RouteScoringStrategy «Strategy»,
                Itinerary, Leg, Disruption, PlaceResolver
Infrastructure  RealtimeFeed ← GtfsRealtimeAdapter «Adapter», RealtimeFeedDecorator «Decorator»,
                GtfsStaticLoader, SQLite repositories, AppConfig
```

## Technology (Stage 2)

| Concern | Choice |
|---|---|
| Language, build | Java 21, Maven |
| GUI | JavaFX 21 (`detour gui`); map drawn on a Canvas, works offline |
| CLI | picocli, command `detour`, `--json` on every command |
| LLM | Google Gemini API (REST generateContent with function calling), no LangChain4j |
| Transit data | TTC GTFS schedule (City of Toronto Open Data) + TTC GTFS-Realtime (`bustime.ttc.ca/gtfsrt`) |
| Storage | SQLite (`sqlite-jdbc`) behind repository interfaces |
| Unit tests | JUnit 5 (170+ tests, no network needed: scripted LLM, local fake Gemini server, recorded feeds) |
| Agent tests | KUMA (Python SDK) driving `detour ... --json` as a subprocess and reading `trace.jsonl` |

## Source Layout

```
pom.xml
src/main/java/ca/yorku/eecs3311/detourto/
  presentation/     DetourCli + one command class per feature, JsonResultWriter, TextResultWriter, ConsoleNotifier
  presentation/gui/ MainWindow, BasePanel + 5 tab panels, MapPanel
  application/      TripController, EventBus, commands, TripMonitorService, trip states,
                    AlertService, CommuteScheduler, BenchmarkRunner
  agent/            TransitAgent + 4 agents, LLMClient, GeminiAdapter, ScriptedLLMClient,
                    ToolRegistry + tools, ResponseParser, GroundingValidator, offline rules
  domain/           TransitNetwork, NetworkView, JourneyPlanner, strategies, Itinerary, Disruption, ...
  eval/             EvalSession (--eval-session for KUMA), TracingLLMClient, StepTrace, OtlpTraceEncoder
  infrastructure/   GtfsRealtimeAdapter, feed decorators, CircuitBreaker, GtfsStaticLoader,
                    SQLite repositories, AppConfig
src/test/java/      JUnit 5 tests mirroring the packages
scenarios/          recorded disruption scenarios for replay and KUMA
tools/              sample data generators
kuma/               Stage 3 KUMA evaluation: Dockerfile, agent profile, course runner, local mock model
```

## Diagrams

Every diagram is delivered in two formats that show the same picture: a **UMLet 15.1 `.uxf` file** and UMLet's own export (SVG, plus a 2x PNG that the report displays). Each set shares a name.

```
docs/diagrams/
  uxf/          28 UMLet files (architecture, 6 class views, 9 pattern views, use case, 11 sequence diagrams)
  svg/          UMLet's SVG export of each .uxf
  png/          the same exports as PNG, what the report displays
  src/          the sources the .uxf files are generated from (build input)
  generators/   the scripts that turn those sources into UMLet XML and run UMLet's exporter
```

The class diagram is one model, `docs/diagrams/src/model.iuml`, cut into six layer views and nine pattern views, so the views cannot disagree with each other or with the sequence diagrams. UMLet has no PlantUML import, so the `.uxf` files are generated rather than redrawn. Every `.uxf` was opened and exported with UMLet 15.1 to confirm it loads without errors, and those exports are the committed images. See [`docs/diagrams/README.md`](docs/diagrams/README.md) for the regeneration commands.

## How I used AI

The course asks us to build with AI tools, so here is how I used them:

- **Claude** was my coding assistant. I worked step by step: generate a feature, build and run it on my machine, check the output, then commit it myself.
- **Gemini** is the model the app itself calls at runtime.

Bugs I found in testing were fixed in later commits. Two examples: the trip monitor clearing a missed connection too early, and station names on the real TTC feed not being found. The Stage 2 report lists every change from the Stage 1 design (original → change → reason → impact), plus the AI tools log.

## Data Licence

Contains information licensed under the Open Government Licence – Toronto.
