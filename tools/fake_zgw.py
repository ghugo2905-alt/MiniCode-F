#!/usr/bin/env python3
"""Fausse passerelle BMW ZGW (HSFZ) pour tester l'appli sans voiture.
TCP 6801 (diagnostic) + UDP 6811 (identification). Usage : python3 fake_zgw.py [ip]"""
import socket, struct, sys, threading

IP = sys.argv[1] if len(sys.argv) > 1 else "127.0.0.1"
VIN = b"WMWXR310X02F56TST"
ECUS = {0x10, 0x12, 0x29, 0x40, 0x60}
RECEIVED_SIDS = []

def frame(ctrl, data): return struct.pack(">IH", len(data), ctrl) + data

def udp():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind((IP, 6811))
    while True:
        d, a = s.recvfrom(1024)
        if d == bytes.fromhex("000000000011"):
            s.sendto(frame(0x11, b"DIAGADR10BMWMAC001A37112233BMWVIN" + VIN), a)

def answer(ecu, uds):
    sid = uds[0]
    if sid == 0x3E: return [b"\x7e\x00"]
    if sid == 0x22 and uds[1:3] == b"\xf1\x90": return [b"\x62\xf1\x90" + VIN]
    if sid == 0x19 and ecu == 0x12:
        return [b"\x7f\x19\x78", b"\x59\x02\xff" + bytes.fromhex("80123409 A1B2C301")]
    if sid == 0x19: return [b"\x59\x02\xff"]
    if sid == 0x14: return [b"\x54"]
    return [bytes([0x7F, sid, 0x11])]

def client(c):
    alive_sent = False
    while True:
        h = c.recv(6, socket.MSG_WAITALL)
        if len(h) < 6: return
        ln, ctrl = struct.unpack(">IH", h)
        d = c.recv(ln, socket.MSG_WAITALL) if ln else b""
        if ctrl == 0x13: continue  # réponse au contrôle de présence
        src, tgt, uds = d[0], d[1], d[2:]
        RECEIVED_SIDS.append(uds[0])
        print(f"reçu {tgt:02X}: {uds.hex(' ')}", flush=True)
        c.sendall(frame(0x02, d[:2] + uds[:4]))          # accusé
        if not alive_sent:
            c.sendall(frame(0x12, b"")); alive_sent = True
        if tgt == 0xDF:
            for e in sorted(ECUS):
                for r in answer(e, uds): c.sendall(frame(0x01, bytes([e, 0xF4]) + r))
        elif tgt in ECUS:
            for r in answer(tgt, uds): c.sendall(frame(0x01, bytes([tgt, 0xF4]) + r))
        else:
            c.sendall(frame(0x43, d[:2]))

threading.Thread(target=udp, daemon=True).start()
srv = socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
srv.bind((IP, 6801)); srv.listen()
print("fausse ZGW prête", flush=True)
while True:
    c, _ = srv.accept()
    threading.Thread(target=client, args=(c,), daemon=True).start()
