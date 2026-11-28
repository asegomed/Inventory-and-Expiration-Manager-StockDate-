import http.cookiejar
import json
import os
from pathlib import Path
import socket
import time
import urllib.error
import urllib.parse
import urllib.request


ADMIN_USERNAME = "admin"
ADMIN_PASSWORD = "ChangeMe123!"


def build_directory(project_root):
    configured = os.environ.get("STOCKDATE_BUILD_DIR")
    if configured:
        return Path(configured)
    local_app_data = os.environ.get("LOCALAPPDATA")
    if local_app_data:
        return Path(local_app_data) / "Stockdate" / "Stockdate" / "build"
    return project_root / "build"


def reserve_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def create_opener():
    cookies = http.cookiejar.CookieJar()
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cookies))


def open_url(opener, url, data=None, headers=None):
    request = urllib.request.Request(url, data=data, headers=headers or {})
    with opener.open(request, timeout=5) as response:
        return response.status, response.read()


def get_json(opener, url):
    _, body = open_url(opener, url)
    return json.loads(body)


def post_json(opener, base_url, path, body):
    csrf = get_json(opener, base_url + "/api/auth/csrf")["token"]
    headers = {
        "Content-Type": "application/json",
        "X-XSRF-TOKEN": csrf,
    }
    return open_url(
        opener,
        base_url + path,
        json.dumps(body).encode("utf-8"),
        headers,
    )


def login_admin(opener, base_url):
    csrf = get_json(opener, base_url + "/api/auth/csrf")["token"]
    form = urllib.parse.urlencode({
        "username": ADMIN_USERNAME,
        "password": ADMIN_PASSWORD,
        "_csrf": csrf,
    }).encode("ascii")
    open_url(
        opener,
        base_url + "/login",
        form,
        {"Content-Type": "application/x-www-form-urlencoded"},
    )
    current_user = get_json(opener, base_url + "/api/auth/me")
    if current_user.get("role") != "ADMIN":
        raise RuntimeError("The smoke-test login did not receive ADMIN access.")


def wait_for_health(process, base_url, log_file, timeout_seconds=90):
    deadline = time.monotonic() + timeout_seconds
    opener = urllib.request.build_opener()
    while time.monotonic() < deadline:
        if process.poll() is not None:
            break
        try:
            health = get_json(opener, base_url + "/actuator/health")
            if health.get("status") == "UP":
                return
        except (OSError, ValueError, urllib.error.URLError):
            time.sleep(1)
    log_file.flush()
    with open(log_file.name, "r", encoding="utf-8", errors="replace") as log:
        details = log.read()[-6000:]
    raise RuntimeError("StockDate did not become healthy.\n" + details)
