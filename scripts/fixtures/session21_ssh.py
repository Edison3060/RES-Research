import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
import threading

import paramiko
import yaml


class FixtureServer(paramiko.ServerInterface):
    def __init__(self, client_key):
        self.client_key = client_key
        self.auth_attempts = 0
        self.commands = []
        self.command_received = threading.Event()

    def get_allowed_auths(self, username):
        return "publickey"

    def check_auth_publickey(self, username, key):
        self.auth_attempts += 1
        if username == "fixture" and key == self.client_key:
            return paramiko.AUTH_SUCCESSFUL
        return paramiko.AUTH_FAILED

    def check_channel_request(self, kind, chanid):
        if kind == "session":
            return paramiko.OPEN_SUCCEEDED
        return paramiko.OPEN_FAILED_ADMINISTRATIVELY_PROHIBITED

    def check_channel_exec_request(self, channel, command):
        self.commands.append(command)
        self.command_received.set()
        return command == b"fixture-marker"


def serve(listener, host_key, server):
    listener.settimeout(10)
    connection, _ = listener.accept()
    with paramiko.Transport(connection) as transport:
        transport.add_server_key(host_key)
        try:
            transport.start_server(server=server)
            channel = transport.accept(8)
            if channel is not None and server.command_received.wait(5):
                channel.sendall(b"fixture-marker-executed\n")
                channel.send_exit_status(0)
                channel.close()
        except (EOFError, paramiko.SSHException):
            if server.auth_attempts:
                raise


def fingerprint(public_key):
    result = subprocess.check_output(
        ["ssh-keygen", "-lf", str(public_key), "-E", "sha256"], text=True
    )
    return result.split()[1]


def main():
    mode, drone = sys.argv[1:]
    assert mode in {"positive", "negative"}
    workflow = yaml.safe_load(Path(".github/workflows/ci.yml").read_text())
    guard, action = workflow["jobs"]["deploy"]["steps"]
    assert action["with"]["fingerprint"] == "${{ secrets.PROD_SSH_HOST_FINGERPRINT }}"
    assert workflow["jobs"]["deploy"]["if"] == "github.ref == 'refs/heads/main'"
    ssh_env = {name: os.environ[name] for name in ("PATH", "LANG") if name in os.environ}
    with tempfile.TemporaryDirectory() as temp:
        console = Path(temp) / "console.pub"
        host = paramiko.RSAKey.generate(2048)
        console.write_text(f"{host.get_name()} {host.get_base64()}\n")
        trusted = fingerprint(console)
        different = paramiko.RSAKey.generate(2048)
        console.write_text(f"{different.get_name()} {different.get_base64()}\n")
        wrong = fingerprint(console)
        assert wrong != trusted
        client = paramiko.RSAKey.generate(2048)
        client_path = Path(temp) / "client"
        client.write_private_key_file(str(client_path))
        cases = [("match", trusted)] if mode == "positive" else [
            ("missing", None), ("malformed", "invalid"), ("mismatch", wrong)
        ]
        for name, value in cases:
            guard_env = {"PATH": ssh_env["PATH"]}
            if value is not None:
                guard_env["PROD_SSH_HOST_FINGERPRINT"] = value
            checked = subprocess.run(
                ["bash", "-c", guard["run"]],
                env=guard_env, capture_output=True, text=True, timeout=8
            )
            if name in ("missing", "malformed"):
                assert checked.returncode == 1 and "::error::" in checked.stdout
                print(f"{name}: guard exit 1, SSH client not invoked")
                continue
            assert checked.returncode == 0
            with (socket.create_server(("127.0.0.1", 0)) as listener,
                  ThreadPoolExecutor(max_workers=1) as executor):
                server = FixtureServer(client)
                worker = executor.submit(serve, listener, host, server)
                result = subprocess.run(
                    [drone],
                    env={**ssh_env, "GITHUB": "true", "INPUT_HOST": "127.0.0.1",
                         "INPUT_PORT": str(listener.getsockname()[1]),
                         "INPUT_USERNAME": "fixture", "INPUT_KEY_PATH": str(client_path),
                         "INPUT_FINGERPRINT": value, "INPUT_SCRIPT": "fixture-marker"},
                    capture_output=True, text=True, timeout=15
                )
                worker.result(timeout=12)
            output = result.stdout + result.stderr
            if name == "match":
                assert result.returncode == 0 and "fixture-marker-executed" in output, output
                assert server.auth_attempts >= 1 and server.commands == [b"fixture-marker"]
            else:
                assert result.returncode != 0 and "fingerprint mismatch" in output.lower(), output
                assert server.auth_attempts == 0 and not server.commands
            print(f"{name}: guard exit 0, SSH exit {result.returncode}, "
                  f"authentication attempts {server.auth_attempts}, commands {len(server.commands)}")


if __name__ == "__main__":
    main()
