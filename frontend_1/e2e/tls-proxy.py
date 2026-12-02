"""Provide the browser with the HTTPS edge used by this disposable test project."""

import http.client
import ssl
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

port, upstream, directory = sys.argv[1:]
tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
tls.load_cert_chain(Path(directory) / "server.crt", Path(directory) / "server.key")
hop_headers = {"connection", "transfer-encoding", "content-length", "upgrade", "keep-alive"}


class Proxy(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def forward(self):
        size = int(self.headers.get("Content-Length", 0))
        data = self.rfile.read(size) if size else None
        headers = {key: value for key, value in self.headers.items() if key.lower() not in hop_headers and key.lower() != "x-forwarded-proto"}
        headers["X-Forwarded-Proto"] = "https"
        connection = http.client.HTTPConnection("127.0.0.1", int(upstream), timeout=15)
        try:
            connection.request(self.command, self.path, body=data, headers=headers)
            response = connection.getresponse()
            body = response.read()
            self.send_response(response.status)
            for key, value in response.getheaders():
                if key.lower() not in hop_headers:
                    self.send_header(key, value)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(body)
        except OSError:
            self.send_error(502)
        finally:
            connection.close()

    do_GET = do_HEAD = do_POST = do_PUT = do_DELETE = forward


with ThreadingHTTPServer(("127.0.0.1", int(port)), Proxy) as server:
    server.socket = tls.wrap_socket(server.socket, server_side=True)
    server.serve_forever()
