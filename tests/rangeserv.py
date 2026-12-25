import http.server, os, re, sys
class H(http.server.SimpleHTTPRequestHandler):
    def send_head(self):
        p = self.translate_path(self.path)
        if not os.path.isfile(p): return super().send_head()
        size = os.path.getsize(p); f = open(p, 'rb')
        r = self.headers.get('Range'); m = re.match(r'bytes=(\d+)-(\d*)', r or '')
        if m:
            a = int(m.group(1)); b = int(m.group(2)) if m.group(2) else size - 1
            self.send_response(206); self.send_header('Content-Range', f'bytes {a}-{b}/{size}')
            f.seek(a); self._left = b - a + 1; length = self._left
        else:
            self.send_response(200); self._left = size; length = size
        self.send_header('Content-Type', 'application/octet-stream'); self.send_header('Content-Length', str(length)); self.send_header('Accept-Ranges', 'bytes'); self.end_headers()
        return f
    def copyfile(self, src, dst):
        left = self._left
        while left > 0:
            b = src.read(min(1 << 20, left))
            if not b: break
            dst.write(b); left -= len(b)
http.server.ThreadingHTTPServer(('0.0.0.0', 8000), H).serve_forever()
