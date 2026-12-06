from contextlib import ExitStack
from http.client import HTTPConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
from urllib.error import HTTPError, URLError
from urllib.request import HTTPSHandler, ProxyHandler, build_opener


CASE_ENV = {
    "APP_DOMAIN": "research.example.test", "ACME_EMAIL": "fixture@example.test",
    "POSTGRES_DB": "research", "POSTGRES_USER": "research",
    "POSTGRES_PASSWORD": "synthetic-local-only",
    "APP_CORS_ORIGINS": "http://localhost:5173", "SEED_USER_EMAIL": "fixture@example.test",
    "SEED_USER_PASSWORD": "synthetic-local-only", "SEED_USER_NAME": "Fixture",
}


def render(compose, *additional_file):
    args = [compose, "-f", "docker-compose.yml", "-f", "docker-compose.prod.yml"]
    return json.loads(subprocess.check_output(
        args + list(additional_file) + ["--profile", "app", "--profile", "tls",
                                        "config", "--format", "json"],
        env={**os.environ, **CASE_ENV}, text=True
    ))["services"]


def assert_release_inventory(verified_console, expected, checkout, services):
    if not verified_console:
        raise ValueError("console identity unverified")
    if checkout != expected:
        raise ValueError("checkout revision mismatch")
    if services["db"].get("ports"):
        raise ValueError("database port published")
    for name, published, target in (("backend", "8090", 8080), ("frontend", "8081", 80)):
        ports = services[name].get("ports", [])
        observed = [(p.get("host_ip"), str(p["published"]), p["target"]) for p in ports]
        if observed != [("127.0.0.1", published, target)]:
            raise ValueError(f"unexpected {name} port binding")


def checkout_sha():
    return subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()


def negative(compose):
    services = render(compose)
    expected = checkout_sha()
    stale = subprocess.check_output(["git", "rev-parse", "HEAD^"], text=True).strip()
    with tempfile.TemporaryDirectory() as temp:
        file = Path(temp) / "unsafe.yml"
        file.write_text('services:\n  db:\n    ports: ["5432:5432"]\n')
        published_db = render(compose, "-f", str(file))
    for trusted, observed, topology, reason in [
        (False, expected, services, "console identity unverified"),
        (True, stale, services, "checkout revision mismatch"),
        (True, expected, published_db, "database port published"),
    ]:
        try:
            assert_release_inventory(trusted, expected, observed, topology)
        except ValueError as error:
            assert str(error) == reason
            print(f"Fixture rejected {reason}")
        else:
            raise AssertionError(f"Unexpected acceptance of {reason}")


class Upstream(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.server.fixture_role == "api":
            if self.path != "/api/health":
                self.send_error(404)
                return
            body = json.dumps({
                "status": "UP", "proto": self.headers["X-Forwarded-Proto"],
                "host": self.headers["X-Forwarded-Host"],
            }).encode()
        else:
            body = b'<div id="root"></div>'
        self.send_response(200)
        if self.server.fixture_role == "api":
            self.send_header("Set-Cookie", "XSRF-TOKEN=fixture; Secure; SameSite=Lax")
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


def start_upstream(stack, name):
    server = stack.enter_context(ThreadingHTTPServer(("127.0.0.1", 0), Upstream))
    server.fixture_role = name
    worker = threading.Thread(target=server.serve_forever, daemon=True)
    worker.start()
    stack.callback(worker.join)
    stack.callback(server.shutdown)
    return server.server_port


def available_ports():
    with (socket.create_server(("127.0.0.1", 0)) as http,
          socket.create_server(("127.0.0.1", 0)) as https):
        return http.getsockname()[1], https.getsockname()[1]


def positive(compose, caddy):
    services = render(compose)
    expected = checkout_sha()
    assert_release_inventory(True, expected, expected, services)
    assert {(str(p["published"]), p["target"], p["protocol"]) for p in services["caddy"]["ports"]} == {
        ("80", 80, "tcp"), ("443", 443, "tcp"), ("443", 443, "udp"),
    }
    print("Rendered production Compose: database unpublished, backend/frontend loopback only")
    with ExitStack() as stack:
        work = Path(stack.enter_context(tempfile.TemporaryDirectory()))
        api = start_upstream(stack, "api")
        spa = start_upstream(stack, "spa")
        http_port, https_port = available_ports()
        canonical = Path("Caddyfile").read_text()
        config = canonical.replace(
            "  email ", f"  admin off\n  skip_install_trust\n  http_port {http_port}\n"
            f"  https_port {https_port}\n  default_bind 127.0.0.1\n  email ", 1
        ).replace("{$APP_DOMAIN} {", "{$APP_DOMAIN} {\n  tls internal", 1)
        config = config.replace("backend:8080", f"127.0.0.1:{api}")
        config = config.replace("frontend:80", f"127.0.0.1:{spa}")
        assert config != canonical and "tls internal" in config
        caddyfile = work / "Caddyfile"
        caddyfile.write_text(config)
        env = {**os.environ, **CASE_ENV, "APP_DOMAIN": "localhost",
               "XDG_DATA_HOME": str(work), "XDG_CONFIG_HOME": str(work)}
        log = stack.enter_context((work / "caddy.log").open("w"))
        process = stack.enter_context(subprocess.Popen(
            [caddy, "run", "--config", str(caddyfile), "--adapter", "caddyfile"],
            env=env, stdout=log, stderr=log,
        ))
        stack.callback(process.terminate)
        authority = work / "caddy/pki/authorities/local/root.crt"
        for _ in range(100):
            if authority.exists():
                try:
                    with socket.create_connection(("127.0.0.1", https_port), timeout=0.2):
                        break
                except OSError:
                    pass
            if process.poll() is not None:
                raise RuntimeError((work / "caddy.log").read_text())
            time.sleep(0.1)
        else:
            raise RuntimeError((work / "caddy.log").read_text())
        base = f"https://localhost:{https_port}"
        trust = ssl.create_default_context(cafile=str(authority))
        client = build_opener(ProxyHandler({}), HTTPSHandler(context=trust))
        with client.open(f"{base}/api/health", timeout=5) as response:
            assert json.load(response) == {
                "status": "UP", "proto": "https", "host": f"localhost:{https_port}",
            }
            assert response.headers["Strict-Transport-Security"] == "max-age=31536000"
            assert response.headers["Content-Security-Policy"]
            assert response.headers["X-Content-Type-Options"] == "nosniff"
            assert response.headers["X-Frame-Options"] == "DENY"
            assert response.headers["Referrer-Policy"] == "strict-origin-when-cross-origin"
            assert response.headers["Set-Cookie"] == "XSRF-TOKEN=fixture; Secure; SameSite=Lax"
        redirect = HTTPConnection("127.0.0.1", http_port, timeout=5)
        stack.callback(redirect.close)
        redirect.request("GET", "/engagements", headers={"Host": "localhost"})
        with redirect.getresponse() as response:
            assert response.status == 308
            assert response.headers["Location"] == "https://localhost/engagements", response.headers["Location"]
        with client.open(f"{base}/engagements", timeout=5) as response:
            assert b'<div id="root"></div>' in response.read()
        try:
            client.open(f"{base}/api/unknown", timeout=5)
        except HTTPError as error:
            assert error.code == 404
            error.close()
        else:
            raise AssertionError("Unknown API path unexpectedly reached the SPA")
        try:
            build_opener(ProxyHandler({})).open(f"{base}/api/health", timeout=5)
        except URLError as error:
            assert isinstance(error.reason, ssl.SSLCertVerificationError)
        else:
            raise AssertionError("Untrusted fixture certificate was accepted")
        print("Real Caddy TLS: trusted certificate, untrusted certificate denied, "
              "HTTP redirect, API routing/404, forwarded scheme/host, headers, cookie and SPA marker")


if __name__ == "__main__":
    mode, compose, caddy = sys.argv[1:]
    assert mode in {"positive", "negative"}
    if mode == "positive":
        positive(compose, caddy)
    else:
        negative(compose)
