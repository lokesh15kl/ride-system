import json
import os
import threading
import time
import urllib.request
import urllib.error
from collections import deque
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

TARGET_HEALTH_URL = os.environ.get("TARGET_HEALTH_URL", "http://ride-service:8083/actuator/health")
LOG_FILE_PATH = os.environ.get("LOG_FILE_PATH", "/var/log/urbanglide/ride-service.log")
SIDECAR_PORT = int(os.environ.get("SIDECAR_PORT", "8093"))
PROBE_INTERVAL_SEC = int(os.environ.get("PROBE_INTERVAL_SEC", "5"))

state_lock = threading.Lock()
state = {
    "sidecar": "urbanglide_ride_sidecar",
    "pattern": "Sidecar Pattern (Log Tailing & Health Probing)",
    "targetService": "ride-service:8083",
    "targetHealth": {
        "status": "STARTING",
        "httpCode": None,
        "latencyMs": None,
        "lastChecked": None,
        "error": None,
    },
    "logTelemetry": {
        "logFile": LOG_FILE_PATH,
        "filePresent": False,
        "totalLines": 0,
        "infoCount": 0,
        "warnCount": 0,
        "errorCount": 0,
    },
    "recentLogs": deque(maxlen=50),
}


def probe_health_loop():
    while True:
        start = time.perf_counter()
        checked_at = datetime.now(timezone.utc).isoformat()
        try:
            req = urllib.request.Request(TARGET_HEALTH_URL, method="GET")
            with urllib.request.urlopen(req, timeout=3) as resp:
                body = resp.read().decode("utf-8", errors="replace")
                latency_ms = round((time.perf_counter() - start) * 1000, 2)
                parsed = json.loads(body)
                status = parsed.get("status", "UNKNOWN")
                with state_lock:
                    state["targetHealth"] = {
                        "status": status,
                        "httpCode": resp.status,
                        "latencyMs": latency_ms,
                        "lastChecked": checked_at,
                        "error": None,
                    }
        except urllib.error.HTTPError as e:
            latency_ms = round((time.perf_counter() - start) * 1000, 2)
            with state_lock:
                state["targetHealth"] = {
                    "status": "DOWN",
                    "httpCode": e.code,
                    "latencyMs": latency_ms,
                    "lastChecked": checked_at,
                    "error": f"HTTP {e.code}",
                }
        except Exception as e:
            latency_ms = round((time.perf_counter() - start) * 1000, 2)
            with state_lock:
                state["targetHealth"] = {
                    "status": "UNREACHABLE",
                    "httpCode": None,
                    "latencyMs": latency_ms,
                    "lastChecked": checked_at,
                    "error": str(e),
                }
        with state_lock:
            h = state["targetHealth"]
            lt = state["logTelemetry"]
            print(
                f"[SIDECAR PROBE] target={TARGET_HEALTH_URL} status={h['status']} "
                f"http={h['httpCode']} latency={h['latencyMs']}ms "
                f"logs_total={lt['totalLines']} warn={lt['warnCount']} err={lt['errorCount']}",
                flush=True,
            )
        time.sleep(PROBE_INTERVAL_SEC)


def tail_logs_loop():
    pos = 0
    while True:
        if not os.path.exists(LOG_FILE_PATH):
            with state_lock:
                state["logTelemetry"]["filePresent"] = False
            time.sleep(2)
            continue

        try:
            file_size = os.path.getsize(LOG_FILE_PATH)
            if file_size < pos:
                pos = 0  # Log rotated/truncated

            with open(LOG_FILE_PATH, "r", encoding="utf-8", errors="replace") as f:
                f.seek(pos)
                new_lines = f.readlines()
                pos = f.tell()

            if new_lines:
                with state_lock:
                    state["logTelemetry"]["filePresent"] = True
                    for raw in new_lines:
                        line = raw.rstrip("\r\n")
                        if not line:
                            continue
                        state["logTelemetry"]["totalLines"] += 1
                        if " ERROR " in line:
                            state["logTelemetry"]["errorCount"] += 1
                        elif " WARN " in line:
                            state["logTelemetry"]["warnCount"] += 1
                        elif " INFO " in line:
                            state["logTelemetry"]["infoCount"] += 1
                        state["recentLogs"].append(line)
                for raw in new_lines[-5:]:
                    line = raw.rstrip("\r\n")
                    if line:
                        print(f"[SIDECAR LOG-TAIL] {line}", flush=True)
            else:
                with state_lock:
                    state["logTelemetry"]["filePresent"] = True
        except Exception as e:
            print(f"[SIDECAR LOG-ERR] {e}", flush=True)

        time.sleep(1)


class SidecarHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path in ("/", "/sidecar/status", "/actuator/health"):
            with state_lock:
                payload = {
                    "sidecar": state["sidecar"],
                    "pattern": state["pattern"],
                    "targetService": state["targetService"],
                    "targetHealth": state["targetHealth"],
                    "logTelemetry": state["logTelemetry"],
                    "recentLogs": list(state["recentLogs"])[-15:],
                }
            self._send_json(200, payload)
        elif self.path == "/sidecar/logs":
            with state_lock:
                payload = {
                    "logFile": state["logTelemetry"]["logFile"],
                    "totalLines": state["logTelemetry"]["totalLines"],
                    "lines": list(state["recentLogs"]),
                }
            self._send_json(200, payload)
        else:
            self._send_json(404, {"error": "Not found"})

    def _send_json(self, code, data):
        body = json.dumps(data, indent=2).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, format, *args):
        return  # Keep stdout clean for sidecar telemetry


if __name__ == "__main__":
    print(f"Starting {state['sidecar']} on port {SIDECAR_PORT}...", flush=True)
    threading.Thread(target=probe_health_loop, daemon=True).start()
    threading.Thread(target=tail_logs_loop, daemon=True).start()
    server = ThreadingHTTPServer(("0.0.0.0", SIDECAR_PORT), SidecarHandler)
    server.serve_forever()

