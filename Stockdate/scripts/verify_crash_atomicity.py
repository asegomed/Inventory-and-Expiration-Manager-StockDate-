from contextlib import closing
import os
import sqlite3
import subprocess
import sys
import tempfile
import threading
import time
from datetime import date, timedelta
from pathlib import Path
from urllib.error import URLError

from verification_helpers import (
    create_opener,
    login_admin,
    post_json,
    reserve_port,
    wait_for_health,
    build_directory,
)


def find_jar():
    build_dir = build_directory(Path(__file__).resolve().parents[1])
    jars = sorted(path for path in (build_dir / "libs").glob("*.jar")
                  if not path.name.endswith("-plain.jar"))
    if not jars:
        raise RuntimeError("No executable JAR found. Run the Gradle bootJar task first.")
    return jars[-1]


def java_command():
    java_home = os.environ.get("JAVA_HOME")
    executable = "java.exe" if os.name == "nt" else "java"
    return str(Path(java_home) / "bin" / executable) if java_home else "java"


def register_batch(opener, base_url, category_id, result):
    payload = {
        "productName": "Crash atomicity marker",
        "categoryId": category_id,
        "quantity": 5,
        "storageLocation": "Fault-injection shelf",
        "expirationDate": (date.today() + timedelta(days=30)).isoformat(),
        "expirationDateType": "USE_BY",
        "pastBestBeforeConfirmed": False,
    }
    try:
        result["response"] = post_json(opener, base_url, "/api/inventory", payload)
    except (OSError, URLError) as error:
        result["error"] = error


def main():
    jar = find_jar()
    with tempfile.TemporaryDirectory(prefix="stockdate-crash-test-") as directory:
        root = Path(directory)
        database = root / "stockdate.db"
        marker = root / "batch-saved.marker"
        log_path = root / "stockdate.log"
        port = reserve_port()
        base_url = f"http://127.0.0.1:{port}"
        environment = os.environ.copy()
        environment["STOCKDATE_ADMIN_PASSWORD"] = "ChangeMe123!"
        with log_path.open("w", encoding="utf-8") as log:
            process = subprocess.Popen(
                [
                    java_command(), "-jar", str(jar),
                    "--spring.profiles.active=fault-injection",
                    f"--stockdate.fault-injection.marker={marker}",
                    f"--spring.datasource.url=jdbc:sqlite:{database}?foreign_keys=on",
                    f"--server.port={port}",
                    "--stockdate.browser.open=false",
                ],
                cwd=root,
                env=environment,
                stdout=log,
                stderr=subprocess.STDOUT,
            )
            try:
                wait_for_health(process, base_url, log)
                with closing(sqlite3.connect(database)) as connection:
                    with connection:
                        connection.execute("INSERT INTO category(name) VALUES ('Dry goods')")
                        category_id = connection.execute(
                            "SELECT id FROM category WHERE name='Dry goods'"
                        ).fetchone()[0]
                opener = create_opener()
                login_admin(opener, base_url)
                result = {}
                request_thread = threading.Thread(
                    target=register_batch,
                    args=(opener, base_url, category_id, result),
                    daemon=True,
                )
                request_thread.start()
                deadline = time.monotonic() + 30
                while time.monotonic() < deadline and not marker.exists():
                    if process.poll() is not None:
                        raise RuntimeError("Application exited before reaching the transaction checkpoint.")
                    time.sleep(0.05)
                if not marker.exists():
                    raise RuntimeError("Batch save did not reach the crash checkpoint in 30 seconds.")

                process.kill()
                process.wait(timeout=15)
                request_thread.join(timeout=5)

            finally:
                if process.poll() is None:
                    process.kill()
                    process.wait(timeout=15)

        with closing(sqlite3.connect(database)) as connection:
            integrity = connection.execute("PRAGMA integrity_check").fetchone()[0]
            batch_count = connection.execute(
                "SELECT COUNT(*) FROM batch WHERE product_name='Crash atomicity marker'"
            ).fetchone()[0]
            movement_count = connection.execute(
                """
                SELECT COUNT(*) FROM stock_movement m
                JOIN batch b ON b.id=m.batch_id
                WHERE b.product_name='Crash atomicity marker'
                """
            ).fetchone()[0]
            foreign_key_errors = connection.execute("PRAGMA foreign_key_check").fetchall()
        if integrity != "ok":
            raise RuntimeError("SQLite integrity check failed: " + integrity)
        if batch_count != 0 or movement_count != 0:
            raise RuntimeError(
                f"Crash left partial data: batches={batch_count}, movements={movement_count}."
            )
        if foreign_key_errors:
            raise RuntimeError("Crash left foreign-key violations: " + repr(foreign_key_errors))
        print("PASS: killed process after batch INSERT but before ENTRY movement")
        print("PASS: SQLite integrity, foreign keys, batch/movement rollback")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, RuntimeError, URLError) as error:
        print("FAIL:", error, file=sys.stderr)
        raise SystemExit(1)
