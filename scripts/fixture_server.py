#!/usr/bin/env python3
"""Offline API/CDN fixtures. Serves only locally generated silent test video."""
import argparse
import http.server
import json
import pathlib
import threading
import urllib.parse

parser = argparse.ArgumentParser()
parser.add_argument("--media", type=pathlib.Path, required=True)
parser.add_argument("--auth-config", type=pathlib.Path)
args = parser.parse_args()
API = "http://10.0.2.2:18999"
CDN = "http://10.0.2.2:18998"
SOURCE = {"key": "fixture", "name": "本地合成测试", "url": API + "/catalog", "isAdult": False}
events = []
lock = threading.Lock()


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def reply(self, status, body, kind="application/json", extra=None):
        if isinstance(body, (dict, list)):
            body = json.dumps(body, ensure_ascii=False).encode()
        elif isinstance(body, str):
            body = body.encode()
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        if extra:
            for key, value in extra.items():
                self.send_header(key, value)
        self.end_headers()
        self.wfile.write(body)

    def record(self):
        event = {"method": self.command, "port": self.server.server_port,
                 "path": urllib.parse.urlsplit(self.path).path,
                 "cookiePresent": bool(self.headers.get("Cookie"))}
        with lock:
            events.append(event)
        print(json.dumps(event), flush=True)

    def verified(self):
        return "ltv_session=fixture-session" in self.headers.get("Cookie", "")

    def do_POST(self):
        self.record()
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
        if self.path == "/api/auth":
            config = json.loads(args.auth_config.read_text()) if args.auth_config and args.auth_config.exists() else {}
            mode = config.get(str(self.server.server_port), {})
            if mode.get("status", 200) != 200:
                return self.reply(mode["status"], {"error": "fixture temporary unavailable"})
            if body.get("password") != mode.get("password", "fixture-pass"):
                return self.reply(401, {"error": "invalid password"})
            return self.reply(200, {"success": True}, extra={"Set-Cookie": "ltv_session=fixture-session; Path=/; Max-Age=3600; HttpOnly; SameSite=Lax"})
        if not self.verified():
            return self.reply(401, {"error": "unauthorized"})
        if self.path == "/api/search":
            rows = [{"sourceKey": "fixture", "sourceName": SOURCE["name"], "vodId": key,
                     "name": name, "year": "2026", "area": "本机", "remarks": "无声合成测试画面"}
                    for key, name in [("direct", "01 原生直连验证"), ("proxy", "02 代理回退验证"), ("extensionless", "03 无扩展名 HLS 验证")]]
            return self.reply(200, {"list": rows, "failures": []})
        return self.reply(404, {})

    def do_GET(self):
        self.record()
        parsed = urllib.parse.urlsplit(self.path)
        query = urllib.parse.parse_qs(parsed.query)
        if parsed.path == "/events":
            return self.reply(200, events)
        if parsed.path == "/api/status":
            return self.reply(200, {"version": "2.24.4", "passwordRequired": True,
                                    "verified": self.verified(), "defaultSources": [SOURCE]})
        if parsed.path.startswith("/api/") and not self.verified():
            return self.reply(401, {"error": "unauthorized"})
        if parsed.path == "/api/detail":
            vod_id = query.get("id", [""])[0]
            target = "/direct-denied.m3u8" if vod_id == "proxy" else "/stream?id=sample" if vod_id == "extensionless" else "/test.m3u8"
            return self.reply(200, {"episodes": [CDN + target, CDN + target],
                                    "videoInfo": {"title": "本地合成视频", "desc": "只用于验证原生解码、遥控器和会话；无声音、无第三方内容。"}})
        proxy = parsed.path == "/api/proxy"
        path = urllib.parse.urlsplit(query.get("url", [""])[0]).path if proxy else parsed.path
        if path == "/direct-denied.m3u8" and not proxy:
            return self.reply(403, "intentional fixture failure", "text/plain")
        if path in ["/test.m3u8", "/direct-denied.m3u8", "/stream"]:
            lines = (args.media / "test.m3u8").read_text().splitlines()
            output = []
            for line in lines:
                if line and not line.startswith("#"):
                    if proxy:
                        line = API + "/api/proxy?url=" + urllib.parse.quote(CDN + "/" + line, safe="")
                    else:
                        line = CDN + "/" + line
                output.append(line)
            return self.reply(200, "\n".join(output) + "\n", "application/vnd.apple.mpegurl")
        name = pathlib.PurePosixPath(path).name
        if name.startswith("segment_") and name.endswith(".ts") and (args.media / name).is_file():
            return self.reply(200, (args.media / name).read_bytes(), "video/mp2t")
        return self.reply(404, {})


servers = [http.server.ThreadingHTTPServer(("127.0.0.1", port), Handler) for port in [18999, 18998]]
for server in servers:
    threading.Thread(target=server.serve_forever, daemon=True).start()
print("Synthetic LibreTV fixture ready on loopback API18999/CDN18998", flush=True)
threading.Event().wait()
