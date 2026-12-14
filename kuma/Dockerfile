# DetourTO evaluation image (based on the KUMA course template; Java 21 for DetourTO).
FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends python3-venv \
    && rm -rf /var/lib/apt/lists/*
RUN python3 -m venv /opt/runner
ENV PATH="/opt/runner/bin:${PATH}"
WORKDIR /lesson
RUN python -m pip install --no-cache-dir "kuma-defuzex[otlp]==0.3.10"
COPY evaluate.py preflight.py java_session.py local_model.py fake_gemini.py ./
COPY requirement.md my-agent.jar /workspace/
# The agent runs with /workspace as its working directory and reads these relative paths.
COPY data /workspace/data
COPY scenarios /workspace/scenarios
# Repeatable sample network and recorded alerts; writable scratch for SQLite, alert cache and trace.
# No API key is stored in the image: pass GEMINI_API_KEY with -e at run time.
ENV GTFS_PATH=data/sample/mini-gtfs \
    TTC_FEED_BASE_URL=data/sample/realtime \
    DB_PATH=/tmp/detourto/detourto.db \
    TRACE_FILE=/tmp/detourto/trace.jsonl \
    LLM_PROVIDER=gemini \
    GEMINI_MODEL=gemini-flash-latest
ENV OTEL_TRACES_EXPORTER=otlp OTEL_METRICS_EXPORTER=none OTEL_LOGS_EXPORTER=none
ENV PYTHONUNBUFFERED=1
CMD ["python", "evaluate.py"]
