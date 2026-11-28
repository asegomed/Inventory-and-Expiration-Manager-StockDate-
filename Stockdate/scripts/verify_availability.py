import argparse
import csv
import json
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path


def check_health(url):
    request = urllib.request.Request(url, headers={"Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=10) as response:
        if response.status != 200:
            return False, "HTTP " + str(response.status)
        payload = json.loads(response.read())
        return payload.get("status") == "UP", payload.get("status", "missing status")


def main():
    parser = argparse.ArgumentParser(description="Measure StockDate health-check availability.")
    parser.add_argument("--url", default="http://localhost:8080/actuator/health")
    parser.add_argument("--duration-hours", type=float, default=8)
    parser.add_argument("--interval-seconds", type=float, default=60)
    parser.add_argument("--minimum-success-rate", type=float, default=99)
    parser.add_argument("--output", type=Path, default=Path("availability-results.csv"))
    args = parser.parse_args()
    if args.duration_hours <= 0 or args.interval_seconds <= 0:
        parser.error("duration and interval must be positive")
    if not 0 <= args.minimum_success_rate <= 100:
        parser.error("minimum-success-rate must be between 0 and 100")

    total = 0
    succeeded = 0
    deadline = time.monotonic() + args.duration_hours * 3600
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("w", newline="", encoding="utf-8") as output:
        writer = csv.writer(output)
        writer.writerow(["timestamp_utc", "success", "detail"])
        while True:
            try:
                ok, detail = check_health(args.url)
            except (OSError, ValueError, urllib.error.URLError) as error:
                ok, detail = False, str(error)
            total += 1
            succeeded += int(ok)
            writer.writerow([
                datetime.now(timezone.utc).isoformat(),
                str(ok).lower(),
                detail,
            ])
            output.flush()
            print(f"{total}: {'UP' if ok else 'FAILED'} - {detail}", flush=True)
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                break
            time.sleep(min(args.interval_seconds, remaining))

    rate = succeeded * 100 / total
    print(f"Availability: {succeeded}/{total} = {rate:.2f}%")
    print(f"Results: {args.output}")
    return 0 if rate >= args.minimum_success_rate else 1


if __name__ == "__main__":
    raise SystemExit(main())
