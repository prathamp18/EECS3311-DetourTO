"""Local Gemini-compatible mock for DetourTO's KUMA preflight (no API key, no network).

Only for local self-checks: it understands simple "A to B" trip requests and returns the same
kinds of answers Gemini would (find_stop tool calls, then the trip JSON). Official KUMA runs use
the real Gemini model. Start it with:  python fake_gemini.py 8765
and run DetourTO with GEMINI_BASE_URL=http://127.0.0.1:8765 GEMINI_API_KEY=local-mock.
"""

import datetime
import json
import re
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

TRIP = re.compile(r"(?:from\s+)?([a-z0-9 .'&-]+?)\s+to\s+([a-z0-9 .'&-]+?)(?=\s+(?:by|at|leaving|arriving|before|around|after)\b|[,.?!]|$)", re.I)
FROM_TO = re.compile(r"\bfrom\s+([a-z0-9 .'&-]+?)\s+to\s+([a-z0-9 .'&-]+?)(?=\s+(?:by|at|leaving|arriving|before|around|after|today|tomorrow)\b|[,.?!]|$)", re.I)
BY = re.compile(r"\b(?:by|before)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?", re.I)
AT = re.compile(r"\b(?:at|leaving at|leave at)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?", re.I)


def text_reply(text):
    return {"candidates": [{"content": {"role": "model", "parts": [{"text": text}]}, "finishReason": "STOP"}],
            "usageMetadata": {"promptTokenCount": 120, "candidatesTokenCount": 30}}


def call_reply(name, args):
    return {"candidates": [{"content": {"role": "model", "parts": [{"functionCall": {"name": name, "args": args}}]},
                            "finishReason": "STOP"}],
            "usageMetadata": {"promptTokenCount": 150, "candidatesTokenCount": 12}}


def clock(match, today, current):
    hour, minute = int(match.group(1)), int(match.group(2) or 0)
    if (match.group(3) or "").lower() == "pm" and hour < 12:
        hour += 12
    day = datetime.date.fromisoformat(today)
    if f"{hour:02d}:{minute:02d}" <= current:      # that time has passed today: use tomorrow
        day += datetime.timedelta(days=1)
    return f"{day.isoformat()}T{hour:02d}:{minute:02d}"


def answer(body):
    system = "".join(p.get("text", "") for p in body.get("systemInstruction", {}).get("parts", []))
    contents = body.get("contents", [])
    user_text, responses = "", []
    for turn in contents:
        for part in turn.get("parts", []):
            if "text" in part and turn.get("role") == "user" and "Request:" in part["text"]:
                user_text, responses = part["text"], []
            if "functionResponse" in part:
                responses.append(part["functionResponse"].get("response", {}))
    request = user_text.split("Request:", 1)[-1].strip()
    now = re.search(r"(\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2})", user_text)
    today = now.group(1) if now else "2026-12-10"
    current = now.group(2) if now else "00:00"

    if "service alerts" in system:
        route = re.search(r"\b(\d{1,3})\b", request)
        return text_reply(json.dumps({"kind": "UNKNOWN", "closed_stop_ids": [],
                                      "affected_route_ids": [route.group(1)] if route else [],
                                      "confidence": 0.3, "summary": "The local mock cannot read free-text alerts."}))
    if "Final answer formats" not in system:
        return text_reply("The local mock only handles trip requests.")
    trip = FROM_TO.search(request) or TRIP.search(request)
    if not trip:
        return text_reply("I can only plan trips between two places.")
    places = [trip.group(1).strip(), trip.group(2).strip()]
    if len(responses) < 2:
        return call_reply("find_stop", {"query": places[len(responses)]})
    ids = []
    for r in responses:
        cands = (r.get("data") or r.get("content", {}).get("data") or {}).get("candidates", []) if isinstance(r, dict) else []
        if not cands and isinstance(r, dict):
            inner = r.get("result") or r.get("output") or r
            if isinstance(inner, str):
                try:
                    inner = json.loads(inner)
                except ValueError:
                    inner = {}
            cands = (inner.get("data") or {}).get("candidates", []) if isinstance(inner, dict) else []
        ids.append(cands[0]["stop_id"] if cands else None)
    if None in ids:
        return text_reply(json.dumps({"type": "clarification", "question": f"I couldn't find '{places[ids.index(None)]}'. Which stop did you mean?",
                                      "candidate_stop_ids": []}))
    trip_json = {"type": "trip", "origin_stop_id": ids[0], "destination_stop_id": ids[1],
                 "time_type": "depart_at", "strategy": "fastest", "avoid_modes": [], "avoid_route_ids": [],
                 "max_walk_meters": 800}
    by, at = BY.search(request), AT.search(request)
    if by:
        trip_json.update(time=clock(by, today, current), time_type="arrive_by")
    elif at:
        trip_json.update(time=clock(at, today, current))
    if re.search(r"no streetcars?|avoid (the )?streetcars?", request, re.I):
        trip_json["avoid_modes"] = ["STREETCAR"]
    return text_reply(json.dumps(trip_json))


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
        data = json.dumps(answer(body)).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    HTTPServer(("127.0.0.1", int(sys.argv[1]) if len(sys.argv) > 1 else 8765), Handler).serve_forever()
