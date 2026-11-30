"""Loopback-only browser test issuer for the Compose override."""

import base64
import hashlib
import html
import importlib.util
import json
import secrets
import ssl
import subprocess
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Lock
from urllib.parse import parse_qs, urlencode, urlsplit

fixture = importlib.util.spec_from_file_location(
    "discovery", "/discovery.py"
)
discovery = importlib.util.module_from_spec(fixture)
fixture.loader.exec_module(discovery)

PORT, APP_ORIGIN = sys.argv[1:]
ISSUER = f"https://auth.library.test:{PORT}/"
CALLBACK = f"{APP_ORIGIN}/login/callback"
CLIENT = "library-e2e-spa"
AUDIENCE = "urn:library:e2e-api"
KEY = "/fixture/signing.key"
ACCOUNTS = {
    "reader": ("fixture|Reader", "Reader"),
    "other": ("fixture|reader", "Other reader"),
    "admin": ("fixture|admin", "Administrator"),
}
pending = {}
codes = {}
lock = Lock()


def base64url(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def sign(claims):
    header = {"alg": "RS256", "kid": "library-test", "typ": "JWT"}
    body = ".".join(base64url(json.dumps(part).encode()) for part in (header, claims))
    signature = subprocess.check_output(["openssl", "dgst", "-sha256", "-sign", KEY], input=body.encode())
    return f"{body}.{base64url(signature)}"


class Issuer(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def respond(self, status, data=b"", content_type="application/json", location=None):
        self.send_response(status)
        if location:
            self.send_header("Location", location)
        if isinstance(data, dict):
            data = json.dumps(data).encode()
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Access-Control-Allow-Origin", APP_ORIGIN)
        self.send_header("Access-Control-Allow-Methods", "POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "content-type, auth0-client")
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        url = urlsplit(self.path)
        query = {key: values[0] for key, values in parse_qs(url.query).items()}
        if url.path == "/.well-known/openid-configuration":
            return self.respond(200, {
                "issuer": ISSUER, "jwks_uri": ISSUER + "jwks", "authorization_endpoint": ISSUER + "authorize",
                "token_endpoint": ISSUER + "oauth/token", "response_types_supported": ["code"],
                "subject_types_supported": ["public"], "id_token_signing_alg_values_supported": ["RS256"],
            })
        if url.path == "/jwks":
            return self.respond(200, {"keys": [self.server.jwk]})
        if url.path in ("/v2/logout", "/oidc/logout"):
            target = query.get("returnTo", query.get("post_logout_redirect_uri"))
            return self.respond(302, location=APP_ORIGIN) if target == APP_ORIGIN else self.respond(400)
        if url.path != "/authorize":
            return self.respond(404)
        if (query.get("client_id") != CLIENT or query.get("redirect_uri") != CALLBACK
                or query.get("audience") != AUDIENCE or query.get("response_type") != "code"
                or query.get("code_challenge_method") != "S256"
                or any(not query.get(key) for key in ("code_challenge", "state", "nonce"))):
            return self.respond(400)
        request_id = secrets.token_urlsafe(24)
        with lock:
            pending[request_id] = query
        choices = "".join(
            f'<button name="account" value="{key}">{html.escape(label)}</button>'
            for key, (_, label) in ACCOUNTS.items()
        )
        return self.respond(200, (
            '<!doctype html><html lang="en"><meta charset="utf-8"><title>Library test identity</title>'
            '<h1>Library test identity</h1><form method="post" action="/login">'
            f'<input type="hidden" name="request" value="{request_id}">{choices}</form>'
        ).encode(), "text/html; charset=utf-8")

    def do_OPTIONS(self):
        self.respond(204)

    def do_POST(self):
        size = int(self.headers.get("Content-Length", "0"))
        if not 0 < size <= 16000:
            return self.respond(400)
        body = self.rfile.read(size)
        if self.path == "/login":
            values = parse_qs(body.decode())
            account = values.get("account", [""])[0]
            with lock:
                authorization = pending.pop(values.get("request", [""])[0], None)
                if authorization is None or account not in ACCOUNTS:
                    return self.respond(400)
                code = secrets.token_urlsafe(32)
                codes[code] = (authorization, account, time.monotonic() + 60)
            return self.respond(302, location=CALLBACK + "?" + urlencode({
                "code": code, "state": authorization["state"],
            }))
        if self.path != "/oauth/token" or self.headers.get("Origin") != APP_ORIGIN:
            return self.respond(400)
        try:
            if self.headers.get_content_type() == "application/x-www-form-urlencoded":
                request = {key: values[0] for key, values in parse_qs(body.decode()).items()}
            else:
                request = json.loads(body)
            if not isinstance(request, dict):
                return self.respond(400)
        except (TypeError, ValueError):
            return self.respond(400)
        with lock:
            redeemed = codes.pop(request.get("code"), None)
        verifier = request.get("code_verifier")
        if (redeemed is None or request.get("client_id") != CLIENT or request.get("redirect_uri") != CALLBACK
                or request.get("grant_type") != "authorization_code" or not isinstance(verifier, str)):
            return self.respond(400)
        authorization, account, expires = redeemed
        if expires < time.monotonic() or base64url(hashlib.sha256(verifier.encode()).digest()) != authorization["code_challenge"]:
            return self.respond(400)
        subject, name = ACCOUNTS[account]
        now = int(time.time())
        claims = {"iss": ISSUER, "sub": subject, "iat": now, "exp": now + 900}
        access = dict(claims, aud=AUDIENCE)
        if account == "admin":
            access["userType"] = "admin"
        return self.respond(200, {
            "access_token": sign(access), "id_token": sign(dict(claims, aud=CLIENT, nonce=authorization["nonce"], name=name)),
            "token_type": "Bearer", "expires_in": 900, "scope": "openid profile",
        })


tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
tls.load_cert_chain("/fixture/server.crt", "/fixture/server.key")
with ThreadingHTTPServer(("0.0.0.0", int(PORT)), Issuer) as server:
    server.jwk = discovery.public_jwk(KEY)
    server.socket = tls.wrap_socket(server.socket, server_side=True)
    server.serve_forever()
