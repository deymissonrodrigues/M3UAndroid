"""Tiny Xtream server with invented titles, used to exercise the TV app on an emulator."""
import io, json, os, subprocess, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
from PIL import Image, ImageDraw, ImageFont

NOW = int(time.time())
BASE = "http://10.0.2.2:8080"
NAMES = ["Maré Alta", "Estação Órion", "Último Cerrado", "Rua das Acácias", "O Relojoeiro", "Vento Sul",
         "Noite de São João", "A Travessia", "Cidade Submersa", "Café Amargo", "Trilha 47", "O Farol Azul"]
SERIES = ["Linha 9", "Panela Velha", "Delegacia Norte", "Casa de Vidro", "Os Vizinhos", "Rota BR-153"]
PLOT = "Uma história inventada para testar o aplicativo: um segredo antigo volta à tona e muda a vida de toda a cidade."
LIVE = [("Globo Anhanguera Goiânia FHD", 1), ("SBT Serra Dourada HD", 1), ("Record Goiás HD", 1), ("Band GO", 1),
        ("Globo SP FHD", 1), ("Canal Esporte 1", 2), ("Canal Esporte 2", 2), ("Cine Ação", 3), ("Cine Comédia", 3)]
vods, info, sid = [], {}, 100
for i, name in enumerate(NAMES):
    copies = [(f"{name} (202{i % 6})", 10)]
    if i % 2 == 0: copies.append((f"{name} (202{i % 6}) 4K", 11))
    if i % 3 == 0: copies += [(f"{name} (202{i % 6}) [L]", 12), (f"{name} (202{i % 6}) [CAM]", 10)]
    for title, category in copies:
        sid += 1
        vods.append(dict(num=sid, name=title, stream_type="movie", stream_id=sid, category_id=str(category),
                         stream_icon=f"{BASE}/img/p{i}.jpg", container_extension="mp4", rating="7.8",
                         added=str(NOW - i * 3600)))
        info[sid] = i
FILLER = int(os.environ.get("FILLER", "25000"))
for n in range(FILLER):
    vods.append(dict(num=9000 + n, name=f"Título de acervo {n} (20{n % 25:02d})" + (" [L]" if n % 4 == 0 else ""), stream_type="movie",
                     stream_id=10000 + n, category_id="10", stream_icon="", container_extension="mp4", added=str(NOW - 9_000_000 - n)))
vods.append(dict(num=1, name="Canal reservado", stream_type="movie", stream_id=99, category_id="19", stream_icon="", container_extension="mp4", added="1"))
info[99] = 0
series = [dict(num=i, name=n, series_id=500 + i, cover=f"{BASE}/img/s{i}.jpg", category_id="20", rating="8.1",
               plot=PLOT, genre="Drama, Suspense", releaseDate="2026-03-01",
               backdrop_path=[f"{BASE}/img/bs{i}.jpg"], last_modified=str(NOW - i * 5000))
          for i, n in enumerate(SERIES)]
live = [dict(num=i, name=n, stream_type="live", stream_id=900 + i, stream_icon=f"{BASE}/img/l{i}.jpg",
             epg_channel_id="same.id", category_id=str(c)) for i, (n, c) in enumerate(LIVE)]
CATS = dict(get_live_categories=[("1", "TV aberta"), ("2", "Esportes"), ("3", "Filmes 24h")],
            get_vod_categories=[("10", "Lançamentos"), ("11", "Filmes 4K"), ("12", "Legendados"), ("19", "Adultos +18")],
            get_series_categories=[("20", "Séries")])

def picture(key):
    wide, live_logo = key.startswith("b"), key.startswith("l")
    n = int("".join(c for c in key if c.isdigit()))
    names = SERIES if "s" in key else [x[0] for x in LIVE] if live_logo else NAMES
    w, h = (1280, 720) if wide else (320, 180) if live_logo else (400, 600)
    hue = (n * 47 + (120 if "s" in key else 200)) % 360
    img = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(img)
    import colorsys
    for y in range(h):
        c = colorsys.hsv_to_rgb(hue / 360, .62, .28 + .5 * (1 - y / h))
        d.line([(0, y), (w, y)], fill=tuple(int(v * 255) for v in c))
    sun = colorsys.hsv_to_rgb(((hue + 180) % 360) / 360, .45, .98)
    r = h // 5
    d.ellipse([w * .62 - r, h * .32 - r, w * .62 + r, h * .32 + r], fill=tuple(int(v * 255) for v in sun))
    for k in range(3):
        base = h * (.56 + k * .13)
        pts = [(x, base + ((x * (k + 2) // 40 + n * 13) % 40)) for x in range(0, w + 40, 40)]
        c = colorsys.hsv_to_rgb(hue / 360, .7, .3 - k * .08)
        d.polygon([(0, h)] + pts + [(w, h)], fill=tuple(int(v * 255) for v in c))
    if not wide:
        try: font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 40 if not live_logo else 26)
        except OSError: font = ImageFont.load_default()
        d.multiline_text((24, h - (150 if not live_logo else 80)), names[n].replace(" ", "\n", 1), font=font, fill="white")
    out = io.BytesIO(); img.save(out, "JPEG", quality=88); return out.getvalue()

VIDEO = "/tmp/preview.mp4"
if not os.path.exists(VIDEO):
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30",
                    "-f", "lavfi", "-i", "sine=440", "-t", "90", "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-movflags", "+faststart", VIDEO], check=True)

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a): print(self.path, flush=True)
    def reply(self, body, kind="application/json", code=200, extra=()):
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body)))
        for k, v in extra: self.send_header(k, v)
        self.end_headers()
        try: self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError): pass
    def do_GET(self):
        if '_info' in self.path: time.sleep(4)
        u = urlparse(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}
        if u.path == "/player_api.php":
            if (q.get("username"), q.get("password")) != ("teste", "teste"):
                return self.reply(json.dumps(dict(user_info=dict(auth=0))).encode())
            action = q.get("action")
            if action in CATS: data = [dict(category_id=a, category_name=b, parent_id=0) for a, b in CATS[action]]
            elif action == "get_live_streams": data = live
            elif action == "get_vod_streams": data = vods
            elif action == "get_series": data = series
            elif action == "get_short_epg":
                import base64
                b = lambda t: base64.b64encode(t.encode()).decode()
                data = dict(epg_listings=[dict(title=b(t), start_timestamp=str(NOW - 1200 + k * 3600), stop_timestamp=str(NOW + 2400 + k * 3600))
                                          for k, t in enumerate(["Jornal da Cidade", "Filme da Noite", "Entrevista"])])
            elif action == "get_vod_info":
                i = info.get(int(q["vod_id"]), 0)
                data = dict(info=dict(plot=PLOT, genre="Drama, Aventura", rating="7.8", releasedate=f"202{i % 6}-05-01",
                                      duration="01:52:00", cast="Elenco inventado",
                                      backdrop_path=[f"{BASE}/img/bp{i}.jpg"]), movie_data={})
            elif action == "get_series_info":
                eps = lambda s: [dict(id=str(s * 100 + e), episode_num=e, title=f"Capítulo {e}", container_extension="mp4",
                                      season=s, info=dict(plot=PLOT)) for e in range(1, 7)]
                data = dict(info=dict(plot=PLOT, genre="Drama", rating="8.1", releaseDate="2026-03-01",
                                      backdrop_path=[f"{BASE}/img/bs{int(q['series_id']) - 500}.jpg"]), episodes={"1": eps(1), "2": eps(2)})
            else: data = dict(user_info=dict(auth=1, status="Active", username="teste", allowed_output_formats=["m3u8", "ts"]),
                              server_info=dict(url="10.0.2.2", port="8080", https_port="443", server_protocol="http"))
            return self.reply(json.dumps(data).encode())
        if u.path.startswith("/img/"): return self.reply(picture(u.path[5:-4]), "image/jpeg")
        if u.path.startswith(("/movie/", "/series/", "/live/")):
            data = open(VIDEO, "rb").read(); r = self.headers.get("Range")
            if r:
                a, _, b = r.split("=")[1].partition("-"); a = int(a); b = int(b) if b else len(data) - 1
                return self.reply(data[a:b + 1], "video/mp4", 206, [("Content-Range", f"bytes {a}-{b}/{len(data)}"), ("Accept-Ranges", "bytes")])
            return self.reply(data, "video/mp4", 200, [("Accept-Ranges", "bytes")])
        self.reply(b"", code=404)

if __name__ == "__main__": ThreadingHTTPServer(("0.0.0.0", 8080), Handler).serve_forever()
