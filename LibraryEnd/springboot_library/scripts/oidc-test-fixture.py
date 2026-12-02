"""Serve loopback OIDC metadata and a public test signing key."""

import base64
import http.server
import json
import ssl
import subprocess
import sys
from pathlib import Path


class DiscoveryHandler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        issuer = f"https://127.0.0.1:{self.server.server_port}"
        if self.path == "/.well-known/openid-configuration":
            response = {
                "issuer": issuer,
                "authorization_endpoint": f"{issuer}/authorize",
                "token_endpoint": f"{issuer}/token",
                "userinfo_endpoint": f"{issuer}/userinfo",
                "jwks_uri": f"{issuer}/jwks",
                "response_types_supported": ["code"],
                "subject_types_supported": ["public"],
                "id_token_signing_alg_values_supported": ["RS256"],
            }
        elif self.path == "/jwks":
            response = {"keys": [self.server.jwk]}
        else:
            self.send_error(404)
            return

        content = json.dumps(response).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(content)))
        self.end_headers()
        self.wfile.write(content)


def public_jwk(signing_key):
    modulus = subprocess.check_output(
        ["openssl", "rsa", "-in", signing_key, "-noout", "-modulus"], text=True
    ).strip().removeprefix("Modulus=")
    encoded = base64.urlsafe_b64encode(bytes.fromhex(modulus)).rstrip(b"=").decode("ascii")
    return {"kty": "RSA", "use": "sig", "alg": "RS256", "kid": "library-test", "n": encoded, "e": "AQAB"}


def main(port_file, certificate, private_key, signing_key):
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.load_cert_chain(certificate, private_key)
    with http.server.ThreadingHTTPServer(("127.0.0.1", 0), DiscoveryHandler) as server:
        server.jwk = public_jwk(signing_key)
        server.socket = tls.wrap_socket(server.socket, server_side=True)
        Path(port_file).write_text(str(server.server_port), encoding="utf-8")
        server.serve_forever()


if __name__ == "__main__":
    main(*sys.argv[1:])
