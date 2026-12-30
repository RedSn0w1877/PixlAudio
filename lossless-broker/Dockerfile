# syntax=docker/dockerfile:1
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    SQLITE_PATH=/data/broker.db

WORKDIR /app

# Create non-root user and persistent SQLite data directory
RUN useradd --create-home --uid 10001 broker \
    && mkdir -p /data \
    && chown -R broker:broker /app /data

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY app ./app

USER broker

VOLUME ["/data"]
EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/healthz', timeout=3)" || exit 1

# Run a single Uvicorn worker so SQLite, in-flight fetch deduplication, and the
# 60-day cleanup scheduler stay coordinated in one process.
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
