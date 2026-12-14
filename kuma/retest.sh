#!/usr/bin/env bash
# Replays the exact inputs of an official KUMA Case through one --eval-session (one Java session),
# against a given image tag, with the real Gemini model. No KUMA credits are used.
# Usage (from kuma/):  bash retest.sh <image-tag> <case-number>     e.g.  bash retest.sh before 03
set -euo pipefail
TAG="$1"; N="$2"
[ -n "${GEMINI_API_KEY:-}" ] || { echo "Set GEMINI_API_KEY first"; exit 1; }
mkdir -p retest/$TAG
docker run --rm -i -e GEMINI_API_KEY ${GEMINI_MODEL:+-e GEMINI_MODEL} \
  detourto-eval:$TAG sh -c "cd /workspace && java -jar my-agent.jar --eval-session" \
  < retest/inputs/case$N.jsonl > retest/$TAG/case$N.jsonl 2> retest/$TAG/case$N.stderr.txt
python3 - "$TAG" "$N" <<'PY'
import json, sys
tag, n = sys.argv[1], sys.argv[2]
ins = [json.loads(l) for l in open(f"retest/inputs/case{n}.jsonl")]
outs = [json.loads(l) for l in open(f"retest/{tag}/case{n}.jsonl")]
with open(f"retest/{tag}/case{n}.txt", "w") as f:
    for i, o in zip(ins, outs):
        f.write(f"===== Input {i['id']} =====\n{i['input']}\n----- DetourTO ({tag}) -----\n{o['output']}\n\n")
print(f"Saved retest/{tag}/case{n}.txt ({len(outs)} answers)")
PY
