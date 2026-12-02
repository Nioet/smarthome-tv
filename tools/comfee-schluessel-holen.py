"""Holt IP, Geräte-ID, Token und Key eines Comfee-/Midea-Luftentfeuchters (Typ 0xA1, Protokoll V3).

Voraussetzung:  python3 -m venv venv && venv/bin/pip install msmart-ng
Aufruf:         venv/bin/python -I comfee-schluessel-holen.py

Ablauf: Sucht den Luftentfeuchter im WLAN, fragt nach E-Mail und Passwort deines MSmartHome-Kontos
(Passwort wird nicht angezeigt und nicht gespeichert), holt Token und Key aus der Midea-Cloud und prüft
sie mit einer echten Verbindung zum Gerät. Ergebnis: comfee-schluessel.json (nur für dich lesbar).

Hinweise (Stand Dez. 2026): Die eingebauten Konten von msmart-ng bekommen keine Token mehr, deshalb das eigene Konto.
Die MSmartHome-Cloud verlangt beim Token-Abruf zusätzlich die Geräte-ID ("applianceCodes"). Bei Fehler 65027
("zu viele angemeldete Geräte") das Konto in der App kurz abmelden und es erneut versuchen.
"""
import asyncio, getpass, json, os, sys
from msmart.base_device import Device
from msmart.cloud import BaseCloud, SmartHomeCloud
from msmart.discover import Discover
from msmart.lan import LAN, Security

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "comfee-schluessel.json")
DEV_FILE = os.path.join(HERE, "comfee-login-geraet.txt")

# msmart-ng stürzt bei unbekannten Gerätetypen (Luftentfeuchter) ab: abfangen
_orig = Device.construct.__func__
@classmethod
def _construct(cls, *, type, **kw):
    kw.pop("device_type", None)
    return _orig(cls, type=type, **kw)
Device.construct = _construct

async def main():
    devs = [d for d in await Discover.discover(discovery_packets=5, auto_connect=False) if d.type == 0xA1]
    if not devs:
        print("Kein Luftentfeuchter (Typ 0xA1) im WLAN gefunden."); return 1
    for i, d in enumerate(devs):
        print(f"[{i}] {d.name}  IP {d.ip}  ID {d.id}  Protokoll V{d.version}")
    d = devs[int(input("Welches Gerät? ") or 0)] if len(devs) > 1 else devs[0]
    if d.version != 3:
        print("Gerät nutzt kein V3: Token und Key werden nicht gebraucht (IP und ID reichen)."); return 0

    if not os.path.exists(DEV_FILE):
        open(DEV_FILE, "w").write(os.urandom(8).hex())
    BaseCloud.DEVICE_ID = open(DEV_FILE).read().strip()  # feste Login-Geräte-ID
    account = input("E-Mail deines MSmartHome-Kontos: ").strip()
    password = getpass.getpass("Passwort (wird nicht angezeigt): ")
    cloud = SmartHomeCloud("DE", account=account, password=password)
    await cloud.login()
    for endian in ("little", "big"):
        udpid = Security.udpid(d.id.to_bytes(6, endian)).hex()
        try:
            resp = await cloud._api_request("/v1/iot/secure/getToken",
                                            cloud._build_request_body({"udpid": udpid, "applianceCodes": str(d.id)}))
            t = [x for x in (resp or {}).get("tokenlist", []) if x.get("udpId") == udpid][0]
            lan = LAN(d.ip, d.port, d.id)
            await lan.authenticate(bytes.fromhex(t["token"]), bytes.fromhex(t["key"]))
        except Exception as e:
            print(f"({endian}) nicht passend: {type(e).__name__}"); continue
        fd = os.open(OUT, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w") as f:
            json.dump({"ip": d.ip, "id": d.id, "token": t["token"], "key": t["key"]}, f, indent=2)
        print(f"Fertig: geprüft und gespeichert in {OUT}"); return 0
    print("Keine gültigen Schlüssel gefunden."); return 1

sys.exit(asyncio.run(main()))
