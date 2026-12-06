from datetime import datetime, timedelta, timezone
from http.client import HTTPConnection
from http.cookiejar import CookieJar
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import ssl
import subprocess
import tempfile
import threading
from urllib.error import HTTPError, URLError
from urllib.request import HTTPCookieProcessor, HTTPSHandler, ProxyHandler, Request, build_opener


def output(*args):
    return subprocess.check_output(args, text=True).strip()


def images():
    return tuple(
        output("docker", "inspect", "--format", "{{.Image}}", f"research-{service}")
        for service in ("backend", "frontend")
    )


class LoopbackGateway(BaseHTTPRequestHandler):
    def relay(self):
        if self.path == "/api/health" and self.server.health_fault:
            if self.server.health_fault == "unavailable":
                self.send_error(503)
                return
            self.send_response(200)
            self.end_headers()
            self.wfile.write(b'{"app":"research","status":"UP","timestamp":"2000-01-01T00:00:00Z"}')
            return
        headers = {
            name: self.headers[name] for name in ("Cookie", "Content-Type", "X-XSRF-TOKEN")
            if name in self.headers
        }
        headers["X-Forwarded-Proto"] = "https"
        body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        upstream = HTTPConnection("127.0.0.1", 8080, timeout=10)
        try:
            upstream.request(self.command, self.path, body or None, headers)
            result = upstream.getresponse()
            self.send_response(result.status)
            for name, value in result.getheaders():
                if name.lower() in {"content-type", "set-cookie"}:
                    self.send_header(name, value)
            self.end_headers()
            self.wfile.write(result.read())
        finally:
            upstream.close()

    do_GET = relay
    do_POST = relay

    def log_message(self, *args):
        pass


def verify_health(request, target, checkout, expected_images, running_images):
    if target != checkout or expected_images != running_images:
        raise ValueError("running revision or image mismatch")
    try:
        health = request("/api/health")
    except HTTPError as error:
        error.close()
        raise ValueError(f"health HTTP {error.code}") from None
    if (health["app"], health["status"]) != ("research", "UP"):
        raise ValueError("health is not UP")
    timestamp = datetime.fromisoformat(health["timestamp"])
    if abs(datetime.now(timezone.utc) - timestamp) > timedelta(seconds=60):
        raise ValueError("stale health observation")


def require_denial(probe, expected):
    try:
        probe()
    except ValueError as error:
        if str(error) != expected:
            raise
        print(f"Denied: {expected}", flush=True)
    else:
        raise AssertionError(f"Missing denial: {expected}")


def main():
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise SystemExit("Requires the disposable GitHub Actions Compose stack")
    project = os.environ["COMPOSE_PROJECT_NAME"]
    assert project.startswith("research-ci-")
    for service in ("backend", "frontend"):
        assert output("docker", "inspect", "--format",
                      '{{index .Config.Labels "com.docker.compose.project"}}',
                      f"research-{service}") == project
    target = os.environ["GITHUB_SHA"]
    checkout = output("git", "rev-parse", "HEAD")
    expected_images = tuple(
        output("docker", "image", "inspect", "--format", "{{.Id}}", f"{project}-{service}")
        for service in ("backend", "frontend")
    )
    before = images()
    with tempfile.TemporaryDirectory() as work:
        cert, key = (str(Path(work) / name) for name in ("localhost.crt", "localhost.key"))
        subprocess.run(
            ["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
             "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost",
             "-keyout", key, "-out", cert],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=True,
        )
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.load_cert_chain(cert, key)
        with ThreadingHTTPServer(("127.0.0.1", 0), LoopbackGateway) as server:
            server.health_fault = None
            server.socket = context.wrap_socket(server.socket, server_side=True)
            worker = threading.Thread(target=server.serve_forever)
            worker.start()
            try:
                origin = f"https://localhost:{server.server_port}"
                cookies = CookieJar()
                trusted = ssl.create_default_context(cafile=cert)
                client = build_opener(ProxyHandler({}), HTTPSHandler(context=trusted),
                                      HTTPCookieProcessor(cookies))

                def request(path, data=None, headers=None):
                    with client.open(Request(origin + path, data, headers or {}), timeout=15) as response:
                        assert response.status == 200
                        return json.load(response)

                verify_health(request, target, checkout, expected_images, before)
                csrf = next(cookie.value for cookie in cookies if cookie.name == "XSRF-TOKEN")
                email = os.environ["SEED_USER_EMAIL"]
                credentials = json.dumps({"email": email, "password": os.environ["SEED_USER_PASSWORD"]})
                assert request("/api/auth/login", credentials.encode(), {
                    "Content-Type": "application/json", "X-XSRF-TOKEN": csrf,
                })["email"] == email
                assert request("/api/auth/me")["email"] == email
                assert isinstance(request("/api/engagements"), list)
                print(f"Verified synthetic TLS, health, authenticated read and CI stack revision {checkout}",
                      flush=True)

                require_denial(lambda: verify_health(request, target, "0" * 40, expected_images, before),
                               "running revision or image mismatch")
                require_denial(lambda: verify_health(request, target, checkout, expected_images, before[::-1]),
                               "running revision or image mismatch")
                for fault, reason in (("unavailable", "health HTTP 503"), ("stale", "stale health observation")):
                    server.health_fault = fault
                    require_denial(lambda: verify_health(request, target, checkout, expected_images, before),
                                   reason)
                server.health_fault = None
                for url, context in (
                    (origin, ssl.create_default_context()),
                    (f"https://127.0.0.1:{server.server_port}", trusted),
                ):
                    untrusted = build_opener(ProxyHandler({}), HTTPSHandler(context=context))
                    try:
                        with untrusted.open(url + "/api/health", timeout=5):
                            raise AssertionError("Invalid TLS endpoint passed")
                    except URLError as error:
                        assert isinstance(error.reason, ssl.SSLCertVerificationError)
                verify_health(request, target, checkout, expected_images, images())
                assert images() == before
                assert request("/api/auth/me")["email"] == email
                print("Untrusted issuer and wrong hostname rejected; live fixtures and session preserved.",
                      flush=True)
            finally:
                server.shutdown()
                worker.join()


if __name__ == "__main__":
    main()
