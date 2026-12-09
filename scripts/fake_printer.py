#!/usr/bin/env python3
"""Fake Bambu printer for CI: MQTT 3.1.1 over TLS on :8883 (user bblp / any access code).
Publishes a running print ("Benchy") whose progress climbs 1% per second, like a real printer's report.
The emulator reaches it at 10.0.2.2. Usage: fake_printer.py cert.pem key.pem
Tests change what it reports by writing "<gcode_state> <task_id> <name>" to STATE_FILE (e.g. "FINISH 4242 Benchy")."""
import json, os, socket, ssl, struct, sys, threading, time

SERIAL = "TESTSERIAL01"
STATE_FILE = "/tmp/fake_printer_state"

def state():
    try:
        parts = open(STATE_FILE).read().split(maxsplit=2)
    except OSError:
        parts = []
    defaults = ["RUNNING", "4242", "Benchy"]
    return parts + defaults[len(parts):]

def recv_exact(conn, n):
    buf = b""
    while len(buf) < n:
        chunk = conn.recv(n - len(buf))
        if not chunk:
            raise ConnectionError("closed")
        buf += chunk
    return buf

def read_packet(conn):
    header = recv_exact(conn, 1)[0]
    mult, length = 1, 0
    while True:
        b = recv_exact(conn, 1)[0]
        length += (b & 0x7F) * mult
        if not b & 0x80:
            break
        mult *= 128
    return header, recv_exact(conn, length) if length else b""

def enc_len(n):
    out = bytearray()
    while True:
        d, n = n % 128, n // 128
        out.append(d | 0x80 if n else d)
        if not n:
            return bytes(out)

def publish(conn, lock, topic, payload):
    t = topic.encode()
    body = struct.pack(">H", len(t)) + t + payload
    with lock:
        conn.sendall(bytes([0x30]) + enc_len(len(body)) + body)

def report(pct):
    gcode, task, name = state()
    return json.dumps({"print": {
        "gcode_state": gcode, "mc_percent": pct, "mc_remaining_time": max(1, 95 - pct),
        "layer_num": pct, "total_layer_num": 100, "subtask_name": name, "task_id": task,
        "nozzle_temper": 219.5, "nozzle_target_temper": 220, "bed_temper": 60, "bed_target_temper": 60,
        "chamber_temper": 31, "print_error": 0,
    }}).encode()

def handle(conn):
    lock = threading.Lock()
    try:
        h, _ = read_packet(conn)
        if h >> 4 != 1:
            return
        with lock:
            conn.sendall(bytes([0x20, 0x02, 0x00, 0x00]))  # CONNACK accepted
        start = time.time()
        def pump():
            while True:
                pct = min(90, 10 + int(time.time() - start))
                publish(conn, lock, f"device/{SERIAL}/report", report(pct))
                time.sleep(1)
        threading.Thread(target=pump, daemon=True).start()
        while True:
            h, body = read_packet(conn)
            kind = h >> 4
            if kind == 8:  # SUBSCRIBE -> SUBACK
                with lock:
                    conn.sendall(bytes([0x90, 0x03]) + body[:2] + b"\x00")
            elif kind == 12:  # PINGREQ -> PINGRESP
                with lock:
                    conn.sendall(bytes([0xD0, 0x00]))
            elif kind == 14:  # DISCONNECT
                return
    except Exception:
        pass
    finally:
        conn.close()

def main():
    if os.path.exists(STATE_FILE):
        os.remove(STATE_FILE)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(sys.argv[1], sys.argv[2])
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("0.0.0.0", 8883))
    srv.listen(5)
    print("fake printer listening on 8883", flush=True)
    while True:
        raw, _ = srv.accept()
        try:
            conn = ctx.wrap_socket(raw, server_side=True)
        except Exception:
            raw.close()
            continue
        threading.Thread(target=handle, args=(conn,), daemon=True).start()

main()
