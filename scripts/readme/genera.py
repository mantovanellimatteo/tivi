#!/usr/bin/env python3
"""Genera le immagini del README (docs/readme) dalle schermate in docs/screenshots e scripts/readme/schermate.

Le schermate vere vengono montate in 3D con HTML e CSS e fotografate da Chrome senza finestra.
Servono Google Chrome e cwebp (brew install webp).  Uso: python3 scripts/readme/genera.py [--en] [nome ...]
Con --en i testi sono in inglese e le immagini vanno in docs/readme/en (le schermate restano quelle).
Prima di aggiungere una schermata: niente dati personali, loghi dei canali sfocati.
"""
import pathlib
import re
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor

QUI = pathlib.Path(__file__).resolve().parent
RADICE = QUI.parent.parent
USCITA = RADICE / "docs/readme"
DISEGNI = RADICE / "app/src/main/res/drawable"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"


# ---- Logo e logotipo: presi dai disegni dell'app, così restano sempre uguali ----

def tracciati(xml):
    out = []
    for p in re.findall(r"<path (.*?)/>", xml, re.S):
        a = dict(re.findall(r'android:(\w+)="([^"]*)"', p))
        fill = a.get("fillColor", "#00000000")
        s = f'<path d="{a["pathData"]}" fill="{"none" if fill == "#00000000" else fill}"'
        if "strokeColor" in a:
            s += f' stroke="{a["strokeColor"]}" stroke-width="{a["strokeWidth"]}" stroke-linecap="round" stroke-linejoin="round"'
        out.append(s + "/>")
    return "".join(out)


def sfumato(corpo, colore, box, ident):
    x, y, w, h = box
    return (f'<svg viewBox="{x} {y} {w} {h}" style="display:block;width:100%"><defs><linearGradient id="{ident}" gradientUnits="userSpaceOnUse" '
            f'x1="{x}" y1="{y}" x2="{x + w}" y2="{y + h}"><stop offset="0" stop-color="#D3C4FF"/><stop offset="1" stop-color="#7FD3FF"/></linearGradient></defs>'
            + corpo.replace(colore, f"url(#{ident})") + "</svg>")


def logo():
    return sfumato(tracciati((DISEGNI / "logo.xml").read_text()), "#FFFFFF", (16, 24, 144, 125), "g1")


def logotipo():
    dopo = (DISEGNI / "banner.xml").read_text().rsplit("</group>", 1)[1]
    return sfumato(tracciati(dopo), "#B9A3FF", (164, 56, 131, 81), "g2")


def icona(lato):
    """L'icona dell'app, come tessera di vetro."""
    return (f'<div style="width:{lato}px;height:{lato}px;border-radius:{lato * .24}px;display:grid;place-items:center;'
            'background:linear-gradient(155deg,#34375A,#14162A);box-shadow:inset 0 2px 1px rgba(255,255,255,.28),inset 0 0 0 1.5px rgba(255,255,255,.14),'
            f'0 {lato * .16}px {lato * .32}px rgba(0,0,0,.5),0 0 {lato * .6}px rgba(140,120,255,.35)"><div style="width:66%">{logo()}</div></div>')


# ---- Stile ----

CSS = """
*{box-sizing:border-box;margin:0;padding:0}
html,body{background:transparent;overflow:hidden}
body{font-family:'Avenir Next','Helvetica Neue',sans-serif;color:#F6F8FF;-webkit-font-smoothing:antialiased}
.card{position:relative;overflow:hidden;border-radius:30px;background:
 radial-gradient(60% 90% at 8% 0%,rgba(82,60,220,.62),transparent 70%),
 radial-gradient(55% 90% at 100% 10%,rgba(16,128,164,.60),transparent 70%),
 radial-gradient(70% 90% at 68% 115%,rgba(142,42,160,.58),transparent 70%),#080A16}
.card:after{content:'';position:absolute;inset:0;border-radius:30px;border:1.5px solid rgba(255,255,255,.14)}
.txt{position:absolute;z-index:5;top:50%;transform:translateY(-50%)}
.occhiello{font-size:17px;font-weight:700;letter-spacing:.16em;color:#9AD8FF;text-transform:uppercase}
h1{font-weight:700;letter-spacing:-.025em;line-height:1.06}
p{color:#C6CCDC;font-weight:500;line-height:1.45}
.chips{display:flex;gap:10px;flex-wrap:wrap;margin-top:26px}
.chip{padding:9px 17px;border-radius:99px;font-size:17px;font-weight:600;background:rgba(255,255,255,.10);border:1px solid rgba(255,255,255,.18)}
.scena{position:absolute;inset:0;perspective:1900px}
.s3{position:absolute;transform-style:preserve-3d}
.tv{position:absolute;border-radius:16px;background:#0b0c12;padding:9px;
 box-shadow:0 0 0 1.5px rgba(255,255,255,.22),0 50px 90px rgba(0,0,0,.65),0 0 110px rgba(110,130,255,.20)}
.tv img{display:block;width:100%;border-radius:9px}
.tv:after{content:'';position:absolute;inset:9px;border-radius:9px;background:linear-gradient(118deg,rgba(255,255,255,.16),rgba(255,255,255,.03) 32%,transparent 46%)}
"""


def tv(nome, larga, x, y, z):
    file = QUI / "schermate" / nome
    uri = (file if file.exists() else RADICE / "docs/screenshots" / nome).as_uri()
    return f'<div class="tv" style="width:{larga}px;left:{x}px;top:{y}px;transform:translateZ({z}px)"><img src="{uri}"></div>'


def scena(x, y, gira, *schermi):
    return f'<div class="s3" style="left:{x}px;top:{y}px;transform:{gira}">{"".join(schermi)}</div>'


VERSO_SX = "rotateY(-26deg) rotateX(9deg) rotateZ(2deg)"
VERSO_DX = "rotateY(26deg) rotateX(9deg) rotateZ(-2deg)"
PILA = "rotateX(50deg) rotateZ(-32deg)"


def tre(viola, satellite, vetro):
    """Le tre TV dei pannelli, sempre nello stesso ordine: Viola davanti, poi Blu satellite, in fondo Vetro liquido."""
    return tv(vetro + "-vetro.jpg", 480, 60, -80, -200), tv(satellite + "-satellite.jpg", 480, 420, 0, -70), tv(viola + "-viola.jpg", 590, 90, 180, 90)


# ---- Immagini: ognuna restituisce (larghezza, altezza, html) ----

def copertina():
    s = scena(720, 160, "rotateY(-24deg) rotateX(7deg) rotateZ(1.5deg)",
              tv("perte-vetro.jpg", 600, 130, -170, -240), tv("live-satellite.jpg", 600, 400, 40, -90), tv("film-viola.jpg", 720, 0, 170, 80))
    return 1600, 800, f'''<div class="card" style="width:1600px;height:800px"><div class="scena">{s}</div>
<div class="txt" style="left:76px;width:560px"><div style="display:flex;align-items:center;gap:34px">{icona(168)}<div style="width:270px">{logotipo()}</div></div>
<h1 style="font-size:50px;margin:46px 0 16px">La tua IPTV, bella<br>come una vera TV.</h1>
<p style="font-size:23px">Dirette, guida, film e serie in un'unica app per Google TV e Android TV. In italiano e in inglese.</p></div></div>'''


def pannello(occhiello, titolo, testo, chips, s, lato="left:68px", largo=560):
    c = "".join(f'<span class="chip">{t}</span>' for t in chips)
    return 1600, 600, f'''<div class="card" style="width:1600px;height:600px"><div class="scena">{s}</div>
<div class="txt" style="{lato};width:{largo}px"><div class="occhiello">{occhiello}</div>
<h1 style="font-size:54px;margin:14px 0 18px">{titolo}</h1><p style="font-size:22px">{testo}</p><div class="chips">{c}</div></div></div>'''


SEGNI = {
    "casa": '<path d="M4 11.500l8-7 8 7V20h-5.500v-5h-5v5H4z"/>',
    "scarica": '<path d="M12 4v10m0 0l-4.500-4.500M12 14l4.500-4.500M5 19.500h14"/>',
    "tema": '<circle cx="12" cy="12" r="8.500"/><path d="M12 3.500a8.500 8.500 0 0 0 0 17z" fill="#fff"/>',
    "tele": '<rect x="3" y="6" width="18" height="12" rx="2.500"/><path d="M8.500 21h7"/>',
    "zero": '<circle cx="12" cy="12" r="8.500"/><path d="M6 6l12 12"/>',
    "scudo": '<path d="M12 3l7.500 3v5.500c0 4.700-3.200 8-7.500 9.500-4.300-1.500-7.500-4.800-7.500-9.500V6z"/><path d="M8.800 12l2.300 2.300 4.200-4.600"/>',
    "stella": '<path d="M12 3.500l2.300 6.200 6.200 2.300-6.200 2.300L12 20.500l-2.300-6.200L3.500 12l6.200-2.300z" fill="#fff"/>',
    "lista": '<path d="M9 6.500h11M9 12h11M9 17.500h11M4.500 6.500h.01M4.500 12h.01M4.500 17.500h.01"/>',
    "avvio": '<path d="M8 5.500l10.500 6.500L8 18.500z" fill="#fff"/>',
    "novita": '<path d="M12 7v5.200l3.500 2"/><path d="M4 12a8 8 0 1 0 2.600-5.900M4 4.500v3.800h3.800"/>',
}


def tessera(segno, colori, lato):
    return (f'<div style="width:{lato}px;height:{lato}px;border-radius:{lato * .28}px;background:linear-gradient(160deg,{colori});display:grid;place-items:center;'
            f'box-shadow:inset 0 1.5px 0 rgba(255,255,255,.4)"><svg width="{lato * .58}" height="{lato * .58}" viewBox="0 0 24 24" fill="none" stroke="#fff" '
            f'stroke-width="2.200" stroke-linecap="round" stroke-linejoin="round">{SEGNI[segno]}</svg></div>')


VIOLA, BLU, VERDEACQUA, ARANCIO, VERDE = "#A07BFF,#6D3FE0", "#4F8DFF,#2F5BEA", "#2CC7B5,#0E8A86", "#FF9A5A,#E8602C", "#46C983,#1D9152"


def numeri():
    v = [("scarica", BLU, "3,2 MB", "Leggera anche<br>sui Chromecast"), ("tema", VIOLA, "5 temi", "Chiari di giorno,<br>scuri la sera"),
         ("tele", VERDEACQUA, "Android 7.1+", "TV, telefoni<br>e tablet"), ("zero", ARANCIO, "0 pubblicità", "Nessun account,<br>nessun tracciamento"),
         ("scudo", VERDE, "AES-256", "Password cifrate<br>sulla tua share")]
    t = "".join(f'''<div style="flex:1;border-radius:26px;padding:26px;background:linear-gradient(160deg,#1B1E37,#0E1020);border:1.5px solid rgba(255,255,255,.13)">
{tessera(s, c, 58)}<h1 style="font-size:34px;margin:20px 0 8px;white-space:nowrap">{n}</h1><p style="font-size:19px;line-height:1.35">{d}</p></div>''' for s, c, n, d in v)
    return 1600, 256, f'<div style="width:1600px;height:256px;display:flex;gap:16px">{t}</div>'


def pulsante(testo, larga, colori="#2A2F52,#171A30"):
    return larga, 64, (f'<div style="width:{larga}px;height:64px;border-radius:32px;background:linear-gradient(160deg,{colori});display:grid;place-items:center;'
                       f'font-size:23px;font-weight:700;box-shadow:inset 0 0 0 1.5px rgba(255,255,255,.25)">{testo}</div>')


IMMAGINI = {
    "copertina": copertina,
    "numeri": numeri,
    "film-e-serie": lambda: pannello(
        "Film e serie TV", "Il catalogo<br>prende vita.", "Trame, voti, cast e trailer. Riprendi da dove eri rimasto, con il prossimo episodio già pronto.",
        ["Continua a guardare", "Da guardare", "Per te"],
        scena(740, 70, VERSO_SX, *tre("scheda", "film", "perte"))),
    "live-tv": lambda: pannello(
        "Live TV e guida", "Dal telecomando,<br>come sempre.", "Cambi canale al volo, sfogli la guida con l'anteprima in diretta e rivedi i programmi già andati in onda.",
        ["Guida TV", "Catchup", "Avvisi", "Registrazioni"],
        scena(20, 70, VERSO_DX, *tre("guida", "live", "guida")), "right:36px", 580),
    "piu-tv": lambda: pannello(
        "Su tutte le tue TV", "Inizi in salotto,<br>finisci in camera.", "Una cartella sul tuo NAS tiene allineate le TV: impostazioni, preferiti, punti di visione e registrazioni.",
        ["Share di rete", "Dati cifrati", "Niente cloud"],
        scena(740, 70, VERSO_SX, *tre("perte", "film", "gruppi"))),
    "launcher": lambda: pannello(
        "TiVì + TiVì Launcher", "Due app,<br>un'unica esperienza.", "La schermata Home della TV che lavora in simbiosi con TiVì: i tuoi canali, lo stesso tema, le stesse impostazioni.",
        ["In versione beta", "Si installa da TiVì", "Niente da configurare"],
        scena(740, 70, VERSO_SX, *tre("launcher-home", "launcher-canali", "film")), largo=620),
    "temi": lambda: pannello(
        "Cinque temi", "Cambia abito<br>alla tua TV.", "Chiari di giorno e scuri dal tramonto, lastre di vetro liquido o il blu dei decoder.",
        ["Automatico", "Vetro liquido", "Blu satellite"],
        scena(120, 245, PILA, tv("scheda-vetro.jpg", 580, 0, 60, -130), tv("film-satellite.jpg", 580, 0, 60, 20), tv("film-viola.jpg", 580, 0, 60, 170)), "right:36px", 580),
    "p-scarica": lambda: pulsante("Scarica l'APK", 230, "#8F6BFF,#4B7BFF"),
    "p-installa": lambda: pulsante("Come si installa", 240),
    "p-novita": lambda: pulsante("Novità", 140),
    "p-beta": lambda: pulsante("Versioni beta", 205),
    "i-launcher": lambda: (68, 68, tessera("casa", VIOLA, 68)),
    "i-perche": lambda: (68, 68, tessera("stella", VIOLA, 68)),
    "i-funzioni": lambda: (68, 68, tessera("lista", BLU, 68)),
    "i-installa": lambda: (68, 68, tessera("scarica", VERDEACQUA, 68)),
    "i-avvio": lambda: (68, 68, tessera("avvio", ARANCIO, 68)),
    "i-novita": lambda: (68, 68, tessera("novita", VERDE, 68)),
}


# ---- Inglese: gli stessi disegni con i testi sostituiti ----

INGLESE = {
    "copertina": [("La tua IPTV, bella<br>come una vera TV.", "Your IPTV, as good<br>as real TV."),
                  ("Dirette, guida, film e serie in un'unica app per Google TV e Android TV. In italiano e in inglese.",
                   "Live channels, guide, films and series in one app for Google TV and Android TV. In English and Italian.")],
    "numeri": [("3,2 MB", "3.2 MB"), ("Leggera anche<br>sui Chromecast", "Light, even<br>on a Chromecast"), ("5 temi", "5 themes"),
               ("Chiari di giorno,<br>scuri la sera", "Light by day,<br>dark at night"), ("TV, telefoni<br>e tablet", "TVs, phones<br>and tablets"),
               ("0 pubblicità", "0 ads"), ("Nessun account,<br>nessun tracciamento", "No account,<br>no tracking"),
               ("Password cifrate<br>sulla tua share", "Passwords encrypted<br>on your share")],
    "film-e-serie": [("Film e serie TV", "Films and series"), ("Il catalogo<br>prende vita.", "The catalogue<br>comes alive."),
                     ("Trame, voti, cast e trailer. Riprendi da dove eri rimasto, con il prossimo episodio già pronto.",
                      "Plots, ratings, cast and trailers. Pick up where you left off, with the next episode ready."),
                     ("Continua a guardare", "Continue watching"), ("Da guardare", "Watchlist"), ("Per te", "For you")],
    "live-tv": [("Live TV e guida", "Live TV and guide"), ("Dal telecomando,<br>come sempre.", "From the remote,<br>as always."),
                ("Cambi canale al volo, sfogli la guida con l'anteprima in diretta e rivedi i programmi già andati in onda.",
                 "Change channel on the fly, browse the guide with a live preview and watch programmes that have already aired."),
                ("Guida TV", "TV guide"), ("Avvisi", "Reminders"), ("Registrazioni", "Recordings")],
    "piu-tv": [("Su tutte le tue TV", "On all your TVs"), ("Inizi in salotto,<br>finisci in camera.", "Start in one room,<br>finish in another."),
               ("Una cartella sul tuo NAS tiene allineate le TV: impostazioni, preferiti, punti di visione e registrazioni.",
                "A folder on your NAS keeps your TVs in sync: settings, favourites, watch progress and recordings."),
               ("Share di rete", "Network share"), ("Dati cifrati", "Encrypted data"), ("Niente cloud", "No cloud")],
    "launcher": [("Due app,<br>un'unica esperienza.", "Two apps,<br>one experience."),
                 ("La schermata Home della TV che lavora in simbiosi con TiVì: i tuoi canali, lo stesso tema, le stesse impostazioni.",
                  "The TV home screen that works hand in hand with TiVì: your channels, the same theme, the same settings."),
                 ("In versione beta", "In beta"), ("Si installa da TiVì", "Installs from TiVì"), ("Niente da configurare", "Nothing to set up")],
    "temi": [("Cinque temi", "Five themes"), ("Cambia abito<br>alla tua TV.", "Give your TV<br>a new look."),
             ("Chiari di giorno e scuri dal tramonto, lastre di vetro liquido o il blu dei decoder.",
              "Light by day and dark from sunset, panes of liquid glass or set-top box blue."),
             (">Automatico<", ">Automatic<"), (">Vetro liquido<", ">Liquid glass<"), (">Blu satellite<", ">Satellite blue<")],
    "p-scarica": [("Scarica l'APK", "Download the APK")],
    "p-installa": [("Come si installa", "Installing")],
    "p-novita": [("Novità", "What's new")],
    "p-beta": [("Versioni beta", "Beta versions")],
}
LARGHI_EN = {"p-scarica": 275, "p-installa": 170, "p-novita": 185}


def in_inglese(nome):
    larga, alta, corpo = IMMAGINI[nome]()
    for da, a in INGLESE[nome]:
        assert da in corpo, (nome, da)
        corpo = corpo.replace(da, a)
    if nome in LARGHI_EN:
        corpo, larga = corpo.replace(f"width:{larga}px", f"width:{LARGHI_EN[nome]}px"), LARGHI_EN[nome]
    return larga, alta, corpo


def crea(nome, inglese=False):
    larga, alta, corpo = in_inglese(nome) if inglese else IMMAGINI[nome]()
    uscita = USCITA / "en" if inglese else USCITA
    k = 2 if alta < 100 else 1.5
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as t:
        t = pathlib.Path(t)
        (t / "p.html").write_text(f'<!doctype html><meta charset="utf-8"><style>{CSS}</style>{corpo}')
        subprocess.run([CHROME, "--headless=new", "--hide-scrollbars", "--no-first-run", "--allow-file-access-from-files", f"--user-data-dir={t}/profilo",
                        f"--force-device-scale-factor={k}", "--default-background-color=00000000", f"--window-size={max(larga, 600)},{alta + 150}",
                        "--virtual-time-budget=3000", f"--screenshot={t}/p.png", (t / "p.html").as_uri()], check=True, capture_output=True, timeout=60)
        subprocess.run(["cwebp", "-quiet", "-q", "88", "-m", "6", "-crop", "0", "0", str(int(larga * k)), str(int(alta * k)),
                        t / "p.png", "-o", uscita / f"{nome}.webp"], check=True)
    return f"{nome}: {(uscita / f'{nome}.webp').stat().st_size // 1024} kB"


if __name__ == "__main__":
    inglese = "--en" in sys.argv
    nomi = [a for a in sys.argv[1:] if a != "--en"] or (INGLESE if inglese else IMMAGINI)
    (USCITA / "en" if inglese else USCITA).mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(4) as ex:
        for riga in ex.map(lambda n: crea(n, inglese), nomi):
            print(riga)
