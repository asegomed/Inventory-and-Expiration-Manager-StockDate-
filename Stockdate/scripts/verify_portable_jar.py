from contextlib import closing
import os
import sqlite3
import subprocess
import sys
import tempfile
from datetime import date, timedelta
from pathlib import Path
from urllib.error import URLError

from verification_helpers import (
    create_opener,
    get_json,
    login_admin,
    open_url,
    post_json,
    reserve_port,
    wait_for_health,
    build_directory,
)


def find_jar(argument):
    if argument:
        jar = Path(argument).resolve()
    else:
        build_dir = build_directory(Path(__file__).resolve().parents[1])
        jars = sorted(path for path in (build_dir / "libs").glob("*.jar")
                      if not path.name.endswith("-plain.jar"))
        if not jars:
            raise RuntimeError("No executable JAR found. Run the Gradle bootJar task first.")
        jar = jars[-1]
    if not jar.is_file():
        raise RuntimeError("Executable JAR not found: " + str(jar))
    return jar


def main():
    jar = find_jar(sys.argv[1] if len(sys.argv) > 1 else None)
    java_home = os.environ.get("JAVA_HOME")
    java = str(Path(java_home) / "bin" / ("java.exe" if os.name == "nt" else "java")) if java_home else "java"
    with tempfile.TemporaryDirectory(prefix="stockdate-portable-") as directory:
        root = Path(directory)
        database = root / "stockdate.db"
        log_path = root / "stockdate.log"
        marker = root / "unused-marker"
        port = reserve_port()
        base_url = f"http://127.0.0.1:{port}"
        environment = os.environ.copy()
        environment["STOCKDATE_ADMIN_PASSWORD"] = "ChangeMe123!"
        with log_path.open("w", encoding="utf-8") as log:
            process = subprocess.Popen(
                [
                    java, "-jar", str(jar),
                    f"--spring.datasource.url=jdbc:sqlite:{database}?foreign_keys=on",
                    f"--server.port={port}",
                    "--stockdate.browser.open=false",
                    f"--stockdate.fault-injection.marker={marker}",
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
                opener = create_opener()
                login_admin(opener, base_url)
                category = get_json(opener, base_url + "/api/categories")[0]
                payload = {
                    "productName": "Portable jar smoke test",
                    "categoryId": category["id"],
                    "quantity": 3,
                    "storageLocation": "Smoke-test shelf",
                    "expirationDate": (date.today() + timedelta(days=30)).isoformat(),
                    "expirationDateType": "USE_BY",
                    "pastBestBeforeConfirmed": False,
                }
                status, response = post_json(opener, base_url, "/api/inventory", payload)
                if status != 201:
                    raise RuntimeError("Batch registration failed: " + response.decode("utf-8"))
                movements = get_json(opener, base_url + "/api/movements")
                if not any(
                    movement["productName"] == payload["productName"]
                    and movement["type"] == "ENTRY"
                    for movement in movements
                ):
                    raise RuntimeError("The smoke-test batch has no ENTRY movement.")
                print("PASS: login, batch registration, ENTRY movement and dashboard health")
                print(f"PASS: executable JAR {jar.name} on {sys.platform}")
            finally:
                if process.poll() is None:
                    process.terminate()
                    try:
                        process.wait(timeout=15)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait(timeout=10)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, RuntimeError, URLError) as error:
        print("FAIL:", error, file=sys.stderr)
        raise SystemExit(1)
