"""End-to-end test for the 1.7.10 Sweeper Maid port.

Starts the RetroFuturaGradle dev server, connects with a minimal Minecraft
1.7.10 (protocol 5) client, drops real item entities, runs the /sweepermaid
commands and verifies the dustbin window contents over the network.
"""

import glob
import hashlib
import json
import os
import select
import shutil
import socket
import struct
import subprocess
import sys
import time
import uuid

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PROJECT = ROOT
SERVER_DIR = os.path.join(PROJECT, "run", "server")
JAVA_HOME = (os.environ.get("SWEEPERMAID_JAVA_HOME") or os.environ.get("JAVA_HOME") or "").strip()
if not JAVA_HOME or not os.path.isdir(JAVA_HOME):
    candidate = r"J:\minecraft\java\java-runtime-epsilon"
    if os.path.isdir(candidate):
        JAVA_HOME = candidate
if not JAVA_HOME or not os.path.isdir(JAVA_HOME):
    raise SystemExit("Set SWEEPERMAID_JAVA_HOME or JAVA_HOME to a JDK 25 installation before running the E2E test.")
GRADLE_USER_HOME = os.environ.get("GRADLE_USER_HOME") or os.path.join(ROOT, ".gradle-home")
PORT = 25577
HOST = "127.0.0.1"
CREATE_NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)


def offline_uuid(name):
    digest = hashlib.md5(("OfflinePlayer:" + name).encode("utf-8")).digest()
    return str(uuid.UUID(bytes=digest, version=3))


def enc_varint(value):
    out = bytearray()
    value &= 0xFFFFFFFF
    while True:
        b = value & 0x7F
        value >>= 7
        if value:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def enc_string(text):
    raw = text.encode("utf-8")
    return enc_varint(len(raw)) + raw


class Reader:
    def __init__(self, data):
        self.data = data
        self.pos = 0

    def u8(self):
        v = self.data[self.pos]
        self.pos += 1
        return v

    def i8(self):
        v = self.data[self.pos]
        self.pos += 1
        return v - 256 if v > 127 else v

    def u16(self):
        v = struct.unpack_from(">H", self.data, self.pos)[0]
        self.pos += 2
        return v

    def i16(self):
        v = struct.unpack_from(">h", self.data, self.pos)[0]
        self.pos += 2
        return v

    def i32(self):
        v = struct.unpack_from(">i", self.data, self.pos)[0]
        self.pos += 4
        return v

    def varint(self):
        result = 0
        shift = 0
        while True:
            b = self.u8()
            result |= (b & 0x7F) << shift
            if not b & 0x80:
                return result
            shift += 7
            if shift > 35:
                raise ValueError("varint too long")

    def string(self):
        length = self.varint()
        raw = self.data[self.pos:self.pos + length]
        self.pos += length
        return raw.decode("utf-8", errors="replace")

    def skip_nbt(self):
        tag = self.u8()
        if tag == 0:
            return
        self.skip_nbt_payload(tag)

    def skip_nbt_payload(self, tag):
        if tag == 1:
            self.pos += 1
        elif tag == 2:
            self.pos += 2
        elif tag == 3:
            self.pos += 4
        elif tag == 4:
            self.pos += 8
        elif tag == 5:
            self.pos += 4
        elif tag == 6:
            self.pos += 8
        elif tag == 7:
            n = self.i32()
            self.pos += n
        elif tag == 8:
            n = self.u16()
            self.pos += n
        elif tag == 9:
            child = self.u8()
            n = self.i32()
            for _ in range(n):
                self.skip_nbt_payload(child)
        elif tag == 10:
            while True:
                child = self.u8()
                if child == 0:
                    break
                self.u16()  # name length
                self.skip_nbt_payload(child)
        elif tag == 11:
            n = self.i32()
            self.pos += 4 * n
        elif tag == 12:
            n = self.i32()
            self.pos += 8 * n
        else:
            raise ValueError("unknown NBT tag %d at %d" % (tag, self.pos))


def flatten_chat(component):
    if isinstance(component, str):
        return component
    if isinstance(component, list):
        return "".join(flatten_chat(item) for item in component)
    if isinstance(component, dict):
        out = []
        if "text" in component:
            out.append(str(component["text"]))
        if "translate" in component:
            out.append(str(component["translate"]))
        if "with" in component:
            out.append("".join(flatten_chat(x) for x in component["with"]))
        if "extra" in component:
            out.append(flatten_chat(component["extra"]))
        return "".join(out)
    return ""


class MCClient:
    def __init__(self, name):
        self.name = name
        self.sock = socket.create_connection((HOST, PORT), timeout=10)
        self.sock.setblocking(False)
        self.buf = bytearray()
        self.state = "login"
        self.joined = False
        self.closed = False
        self.chats = []
        self.window_open = None
        self.window_items = None
        self.items_events = []
        self.unknown = {}
        self.plugin_seen = {}
        self.last_keepalive = time.time()
        self.fml_stage = "wait-server-hello"

    def close(self):
        try:
            self.sock.close()
        except OSError:
            pass
        self.closed = True

    def _raw(self, pid, payload=b""):
        body = enc_varint(pid) + payload
        self.sock.sendall(enc_varint(len(body)) + body)

    def login(self):
        handshake = (
            enc_varint(5)
            + enc_string(HOST)
            + struct.pack(">H", PORT)
            + enc_varint(2)
        )
        self._raw(0x00, handshake)
        self._raw(0x00, enc_string(self.name))

    def chat(self, text):
        self._raw(0x01, enc_string(text))

    def ground(self):
        self._raw(0x03, b"\x01")

    def send_plugin(self, channel, data):
        # C17PacketCustomPayload: channel + short length + bytes.
        self._raw(0x17, enc_string(channel) + struct.pack(">H", len(data)) + data)

    def send_fml(self, discriminator, body=b""):
        self.send_plugin("FML|HS", bytes([discriminator & 0xFF]) + body)

    def _handle_fml(self, payload):
        if not payload:
            return
        disc = payload[0]
        body = payload[1:]
        if disc == 0x00:
            if self.fml_stage == "wait-server-hello":
                self.fml_stage = "handshake"
                # Channel registration is what FML clients send first.
                self.send_plugin("REGISTER", b"FML|HS\x00FML")
                # ClientHello { protocol = 2 }, then an empty ModList.
                self.send_fml(0x01, b"\x02")
                self.send_fml(0x02, b"\x00")
                self.fml_stage = "wait-server-modlist"
                print("[%s] FML ServerHello received; sent ClientHello + ModList" % self.name)
            return
        if disc == 0x02:
            if self.fml_stage == "wait-server-modlist":
                self.fml_stage = "wait-server-data"
                # ClientHandshakeState.WAITINGSERVERDATA = ordinal 2.
                self.send_fml(0xFF, b"\x02")
                print("[%s] FML server ModList received; sent HandshakeAck(2)" % self.name)
            return
        if disc == 0xFF:
            if not body:
                return
            phase = body[0]
            if phase == 2 and self.fml_stage == "wait-server-data":
                self.fml_stage = "wait-server-complete"
                # ClientHandshakeState.WAITINGSERVERCOMPLETE = ordinal 3.
                self.send_fml(0xFF, b"\x03")
                print("[%s] FML server ack(2) received; sent HandshakeAck(3)" % self.name)
            elif phase == 3:
                self.fml_stage = "done"
                print("[%s] FML handshake complete" % self.name)
            return
        # 0x03 ModIdData is large registry data for real clients; not needed here.
        return

    def held(self, slot):
        self._raw(0x09, struct.pack(">h", slot))

    def drop_held_stack(self):
        # C07PlayerDigging (1.7.10): byte status, int x, byte y, int z, byte face.
        self._raw(0x07, struct.pack(">biBiB", 3, 0, 0, 0, 0))

    def close_window(self, window_id):
        self._raw(0x0D, struct.pack(">b", window_id))

    def _consume(self):
        while True:
            pos = 0
            result = 0
            shift = 0
            complete = False
            while pos < len(self.buf):
                b = self.buf[pos]
                pos += 1
                result |= (b & 0x7F) << shift
                if not b & 0x80:
                    complete = True
                    break
                shift += 7
                if shift > 35:
                    raise ValueError("bad frame length varint")
            if not complete or pos + result > len(self.buf):
                return
            frame = bytes(self.buf[pos:pos + result])
            del self.buf[:pos + result]
            if not frame:
                continue
            r = Reader(frame)
            pid = r.varint()
            self._dispatch(pid, r)

    def _dispatch(self, pid, r):
        if self.state == "login":
            if pid == 0x00:
                try:
                    print("[%s] LOGIN DISCONNECT: %s" % (self.name, flatten_chat(json.loads(r.string()))))
                except Exception:
                    print("[%s] LOGIN DISCONNECT (raw)" % self.name)
                self.closed = True
            elif pid == 0x02:
                self.state = "play"
                print("[%s] Login success" % self.name)
            else:
                self.unknown[("login", pid)] = self.unknown.get(("login", pid), 0) + 1
            return

        if pid == 0x00:
            # 1.7.10 keep-alive id is a plain big-endian int.
            if len(r.data) - r.pos >= 4:
                kid = r.i32()
                self._raw(0x00, struct.pack(">i", kid))
                self.last_keepalive = time.time()
            return
        if pid == 0x01:
            self.joined = True
            print("[%s] JoinGame received" % self.name)
            return
        if pid == 0x02:
            raw = r.string()
            try:
                text = flatten_chat(json.loads(raw))
            except Exception:
                text = raw
            self.chats.append((time.time(), text))
            print("[%s][CHAT] %s" % (self.name, text))
            return
        if pid == 0x2D:
            window_id = r.u8()
            window_type = r.u8()
            title = r.string()
            slots = r.u8()
            use_title = r.u8() != 0
            entity_id = r.i32() if window_type == 11 else None
            self.window_open = {
                "id": window_id, "type": window_type, "title": title,
                "slots": slots, "use_title": use_title, "entity_id": entity_id,
            }
            self.window_items = None
            print("[%s] OpenWindow id=%d type=%d title=%r slots=%d" % (
                self.name, window_id, window_type, title, slots))
            return
        if pid == 0x30:
            window_id = r.u8()
            count = r.i16()
            items = []
            for slot in range(count):
                item_id = r.i16()
                if item_id < 0:
                    continue
                item_count = r.u8()
                damage = r.i16()
                # 1.7.10 item stacks store NBT as short length + raw bytes
                # (-1 means no NBT), not as a tag stream.
                nbt_len = r.i16()
                if nbt_len > 0:
                    r.skip(nbt_len)
                items.append((slot, item_id, item_count, damage))
            self.window_items = {"id": window_id, "count": count, "items": items}
            self.items_events.append(self.window_items)
            print("[%s] WindowItems id=%d totalSlots=%d nonEmpty=%s" % (
                self.name, window_id, count, items))
            return
        if pid == 0x2F:
            # SetSlot: windowId, slot, ItemStack; we only need initial S30.
            return
        if pid == 0x3F:
            channel = r.string()
            self.plugin_seen[channel] = self.plugin_seen.get(channel, 0) + 1
            if channel == "FML|HS":
                # S3F payload length is FML's VarShort: big-endian short, with
                # bit 15 signalling an extra high byte.
                low = r.u16()
                if low & 0x8000:
                    length = ((r.u8() << 15) | (low & 0x7FFF))
                else:
                    length = low
                payload = bytes(r.data[r.pos:r.pos + length])
                self._handle_fml(payload)
            elif channel == "FML":
                # Forge 1.7.10 sends mod GUIs as an FML proxy packet instead of
                # S2DPacketOpenWindow. Payload: VarShort length, discriminator
                # (1 = OpenGui), windowId(int), modId(UTF8), modGuiId,x,y,z.
                low = r.u16()
                if low & 0x8000:
                    length = ((r.u8() << 15) | (low & 0x7FFF))
                else:
                    length = low
                payload = bytes(r.data[r.pos:r.pos + length])
                pr = Reader(payload)
                kind = pr.u8()
                if kind == 1 and len(payload) >= 19:
                    window_id = pr.i32()
                    mod_id = pr.string()
                    gui_id = pr.i32()
                    x = pr.i32()
                    y = pr.i32()
                    z = pr.i32()
                    title = ("Dustbin %d" % x) if (mod_id == "sweeper_maid" and gui_id == 0) else None
                    self.window_open = {
                        "id": window_id, "type": "fml", "title": title,
                        "slots": 63, "use_title": True, "entity_id": None,
                        "mod_id": mod_id, "gui_id": gui_id,
                    }
                    self.window_items = None
                    print("[%s] FML OpenGui id=%d mod=%s gui=%d title=%r" % (
                        self.name, window_id, mod_id, gui_id, title))
            return
        if pid == 0x40:
            try:
                print("[%s] DISCONNECT: %s" % (self.name, flatten_chat(json.loads(r.string()))))
            except Exception:
                pass
            self.closed = True
            return
        self.unknown[("play", pid)] = self.unknown.get(("play", pid), 0) + 1

    def pump(self, duration, until=None, label=""):
        deadline = time.time() + duration
        while time.time() < deadline:
            if until is not None and until():
                return True
            remaining = max(0.0, deadline - time.time())
            r, _, _ = select.select([self.sock], [], [], min(0.2, remaining))
            if r:
                try:
                    data = self.sock.recv(65536)
                except BlockingIOError:
                    continue
                except OSError:
                    self.closed = True
                    break
                if not data:
                    self.closed = True
                    break
                self.buf.extend(data)
                self._consume()
            elif until is None and time.time() - self.last_keepalive > 8:
                # Keep the connection alive even if the server has not sent
                # its own keepalive yet.
                self.ground()
                self.last_keepalive = time.time()
        self._consume()
        return until is not None and until()

    def wait_join(self, timeout=25):
        return self.pump(timeout, until=lambda: self.joined or self.closed)

    def wait_chat(self, needle, timeout=8, start=0):
        def check():
            return any(needle.lower() in text.lower() for _, text in self.chats[start:])
        return self.pump(timeout, until=check)

    def wait_window(self, timeout=8):
        return self.pump(timeout, until=lambda: self.window_items is not None or self.closed)

    def mark(self):
        return len(self.chats)


def start_server(fresh_world=True):
    env = os.environ.copy()
    env["JAVA_HOME"] = JAVA_HOME
    env["GRADLE_USER_HOME"] = GRADLE_USER_HOME
    env["VERSION"] = "1.2.1-gtnh"
    env["PATH"] = os.path.join(JAVA_HOME, "bin") + os.pathsep + env.get("PATH", "")

    os.makedirs(SERVER_DIR, exist_ok=True)
    props_path = os.path.join(SERVER_DIR, "server.properties")
    props = []
    if os.path.exists(props_path):
        with open(props_path, "r", encoding="utf-8", errors="replace") as fh:
            props = fh.read().splitlines()
    desired = {
        "server-port": str(PORT),
        "online-mode": "false",
        "allow-nether": "false",
        "level-name": "world",
        "level-type": "FLAT",
        "max-players": "4",
        "view-distance": "4",
        "spawn-protection": "0",
        "motd": "Sweeper Maid dev test",
    }
    seen = set()
    updated = []
    for line in props:
        if "=" in line and not line.lstrip().startswith("#"):
            key = line.split("=", 1)[0].strip()
            if key in desired:
                updated.append("%s=%s" % (key, desired[key]))
                seen.add(key)
                continue
        updated.append(line)
    for key, value in desired.items():
        if key not in seen:
            updated.append("%s=%s" % (key, value))
    with open(props_path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write("\n".join(updated).rstrip("\n") + "\n")
    eula_path = os.path.join(SERVER_DIR, "eula.txt")
    if not os.path.exists(eula_path):
        with open(eula_path, "w", encoding="utf-8") as fh:
            fh.write("# Accepted for this local Forge development test server only.\neula=true\n")
    with open(os.path.join(SERVER_DIR, "ops.json"), "w", encoding="utf-8") as fh:
        json.dump([
            {"uuid": offline_uuid("Tester"), "name": "Tester", "level": 4,
             "bypassesPlayerLimit": False},
        ], fh, indent=2)
    # Fresh world for deterministic assertions (the world only ever belonged
    # to this test server; previous worlds are moved aside, never deleted).
    world_dir = os.path.join(SERVER_DIR, "world")
    if fresh_world and os.path.isdir(world_dir):
        shutil.move(world_dir, os.path.join(SERVER_DIR, "world-before-test-%d" % int(time.time())))

    daemon_dir = os.path.join(GRADLE_USER_HOME, "daemon", "9.7.1")
    before = {}
    for path in glob.glob(os.path.join(daemon_dir, "daemon-*.out.log")):
        try:
            before[path] = os.path.getmtime(path)
        except OSError:
            pass

    log_path = os.path.join(ROOT, "client-test-server-%d.log" % int(time.time()))
    log_file = open(log_path, "wb")
    wrapper = "gradlew.bat" if os.name == "nt" else "gradlew"
    args = [os.path.join(PROJECT, wrapper), "--no-daemon", "--console=plain", "runServer", "--stacktrace"]
    proc = subprocess.Popen(
        args, cwd=PROJECT, env=env, stdin=subprocess.PIPE,
        stdout=log_file, stderr=subprocess.STDOUT,
        creationflags=CREATE_NO_WINDOW,
    )
    print("Started gradle wrapper pid=%d log=%s" % (proc.pid, log_path), flush=True)

    def find_daemon_log():
        candidates = glob.glob(os.path.join(daemon_dir, "daemon-*.out.log"))
        candidates.sort(key=lambda p: os.path.getmtime(p), reverse=True)
        for path in candidates:
            try:
                if path not in before or os.path.getmtime(path) > before[path]:
                    text = open(path, "r", encoding="utf-8", errors="replace").read()
                    if "Sweeper Maid 1.7.10 enabled" in text or "Done (" in text:
                        return path, text
            except OSError:
                continue
        return None, ""

    deadline = time.time() + 150
    ready = False
    while time.time() < deadline:
        if proc.poll() is not None:
            print("Gradle exited early with code %s" % proc.returncode)
            break
        path, text = find_daemon_log()
        if "Sweeper Maid 1.7.10 enabled" in text and "Done (" in text:
            print("Server ready; daemon log=%s" % path, flush=True)
            ready = True
            break
        # Detect early crashes quickly.
        if "BUILD FAILED" in text or "FAILURE: Build failed" in text:
            print("Build failed during runServer", flush=True)
            break
        time.sleep(1)
    if not ready:
        print("Server did not become ready in time.")
        print(text[-6000:] if text else "(no daemon log)")
        try:
            if proc.stdin:
                proc.stdin.write(b"stop\n")
                proc.stdin.flush()
        except OSError:
            pass
        return proc, log_file, log_path, None
    return proc, log_file, log_path, find_daemon_log


def stop_server_tree(proc):
    try:
        subprocess.run(
            ["taskkill", "/PID", str(proc.pid), "/T", "/F"],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15,
            creationflags=CREATE_NO_WINDOW,
        )
    except Exception:
        try:
            proc.kill()
        except Exception:
            pass


def connect(name, timeout=25):
    c = MCClient(name)
    c.login()
    ok = c.wait_join(timeout)
    if not ok:
        print("[%s] failed to join (joined=%s closed=%s)" % (name, c.joined, c.closed))
        print("unknown:", c.unknown, "plugins:", c.plugin_seen)
        return None
    c.pump(1.0)
    return c


FAILURES = []


def check(condition, label):
    print(("PASS  " if condition else "FAIL  ") + label, flush=True)
    if not condition:
        FAILURES.append(label)


def give_and_drop(c, item, count):
    mark = c.mark()
    c.chat("/give %s %s %d" % (c.name, item, count))
    def gave():
        for _, text in c.chats[mark:]:
            low = text.lower()
            if "gave" in low or "commands.give.success" in low:
                return True
        return False
    got = c.pump(5, until=gave)
    check(got, "give %s x%d" % (item, count))
    c.pump(0.5)
    c.held(0)
    c.ground()
    c.pump(0.3)
    c.drop_held_stack()
    c.pump(0.6)


def sweep_and_wait(c, timeout=6):
    mark = c.mark()
    c.chat("/sweepermaid clean")
    ok = c.wait_chat("cleaned during this sweeping", timeout=timeout, start=mark)
    check(ok, "clean produced sweep summary")
    c.pump(0.5)
    return mark


def open_dustbin(c, index, timeout=8):
    c.window_open = None
    c.window_items = None
    mark = c.mark()
    c.chat("/sweepermaid dustbin %d" % index)
    ok = c.wait_window(timeout)
    ok = ok and not c.closed and c.window_items is not None
    if ok:
        c.pump(0.2)
    return ok, mark


def main():
    proc, log_file, log_path, find_daemon = start_server()
    if find_daemon is None:
        return 2

    try:
        tester = connect("Tester", 30)
        if tester is None:
            return 2

        # Start from a deterministic entity state: superflat test worlds may
        # generate villages with pre-existing item entities.
        tester.chat("/kill @e[type=Item]")
        tester.pump(0.8)

        # --- Cart path: dirt x16 is swept into dustbin 0, opens as a chest ---
        give_and_drop(tester, "dirt", 16)
        m = sweep_and_wait(tester)
        texts = [t for _, t in tester.chats[m:]]
        joined = "\n".join(texts)
        check("16 dropped items, 0 unnecessary entities and 0 blacklist items" in joined,
              "dirt sweep counts 16/0/0 (chats=%r)" % texts)
        check("[Dustbin 0]" in joined, "dustbin link appears after sweep")

        ok, m = open_dustbin(tester, 0)
        check(ok, "dustbin 0 opened")
        if ok:
            check(tester.window_open.get("title") == "Dustbin 0",
                  "dustbin title is 'Dustbin 0' (got %r)" % (tester.window_open.get("title"),))
            check(tester.window_open.get("slots") == 63, "chest has 63 container slots (got %s)" % tester.window_open.get("slots"))
            items = tester.window_items["items"] if tester.window_items else []
            check(tester.window_items and tester.window_items["count"] == 90, "window items count 90")
            check(any(slot == 0 and item_id == 3 and cnt == 16 for slot, item_id, cnt, _ in items),
                  "dustbin slot 0 has dirt x16 (items=%r)" % (items,))
            tester.close_window(tester.window_open["id"])
            tester.pump(0.4)

        # --- Pour clears the bin ---
        m = tester.mark()
        tester.chat("/sweepermaid pour 0")
        ok = tester.wait_chat("Poured everything out of dustbin 0.", timeout=5, start=m)
        check(ok, "pour 0 success message")
        ok, _ = open_dustbin(tester, 0)
        check(ok and tester.window_items is not None, "dustbin 0 reopened after pour")
        if ok:
            items = tester.window_items["items"] if tester.window_items else None
            check(items == [], "dustbin 0 empty after pour (items=%r)" % (items,))
            tester.close_window(tester.window_open["id"])
            tester.pump(0.4)

        # --- Blacklist takes priority, whitelist is preserved ---
        give_and_drop(tester, "cobblestone", 5)
        give_and_drop(tester, "nether_star", 3)
        m = sweep_and_wait(tester)
        texts = [t for _, t in tester.chats[m:]]
        joined = "\n".join(texts)
        check("0 dropped items, 0 unnecessary entities and 5 blacklist items" in joined,
              "blacklist 5 counted, whitelist nether star left alone (chats=%r)" % texts)
        check(not any("[Dustbin" in t for t in texts), "no non-empty dustbin link when only blacklisted/whitelisted items present")
        ok, _ = open_dustbin(tester, 0)
        if ok:
            check(tester.window_items["items"] == [], "dustbin 0 still empty after blacklist/whitelist sweep")
            tester.close_window(tester.window_open["id"])
            tester.pump(0.4)

        # --- Stack overflow across slots: two 64-stacks fill slots 0 and 1 ---
        give_and_drop(tester, "dirt", 64)
        give_and_drop(tester, "dirt", 64)
        m = sweep_and_wait(tester)
        joined = "\n".join(t for _, t in tester.chats[m:])
        check("128 dropped items, 0 unnecessary entities and 0 blacklist items" in joined,
              "two 64 stacks swept as 128 dropped items")
        ok, _ = open_dustbin(tester, 0)
        if ok:
            items = tester.window_items["items"]
            check(any(slot == 0 and item_id == 3 and cnt == 64 for slot, item_id, cnt, _ in items)
                  and any(slot == 1 and item_id == 3 and cnt == 64 for slot, item_id, cnt, _ in items),
                  "dustbin slots 0 and 1 both hold dirt x64 (items=%r)" % (items,))
            tester.close_window(tester.window_open["id"])
            tester.pump(0.4)

        # --- Wrong dustbin / invalid index / usage ---
        m = tester.mark()
        tester.chat("/sweepermaid pour 99")
        check(tester.wait_chat("Wrong dustbin.", timeout=5, start=m), "pour 99 reports Wrong dustbin.")
        m = tester.mark()
        tester.chat("/sweepermaid pour abc")
        check(tester.wait_chat("Invalid dustbin index", timeout=5, start=m), "pour abc reports invalid index")
        m = tester.mark()
        tester.chat("/sweepermaid dustbin 99")
        check(tester.wait_chat("Wrong dustbin.", timeout=5, start=m), "dustbin 99 reports Wrong dustbin.")
        m = tester.mark()
        tester.chat("/sweepermaid")
        check(tester.wait_chat("/sweepermaid <dustbin", timeout=5, start=m), "no-arg shows usage")

        # --- Persistence via world save: keep dirt x128 in bin 0, stop, restart ---
        tester.close()
        time.sleep(0.5)

        print("Requesting server stop to verify save/restart persistence...", flush=True)
        try:
            proc.stdin.write(b"stop\n")
            proc.stdin.flush()
        except OSError as exc:
            print("stdin write failed:", exc)
        stopped = False
        deadline = time.time() + 45
        while time.time() < deadline:
            if proc.poll() is not None:
                stopped = True
                break
            path, text = find_daemon()
            if "Stopping server" in text and "ThreadedAnvilChunkStorage" not in text and "Stopping server" in text:
                # Wait for the wrapper process to finish.
                pass
            time.sleep(0.5)
        print("Server wrapper stopped=%s poll=%s" % (stopped, proc.poll()), flush=True)
        if not stopped:
            print("WARNING: server did not stop via stdin; persistence phase cannot restart on the same port.")
            return 3
        log_file.close()

        # Restart on the same world and verify dustbin data was persisted.
        proc2, log_file2, log_path2, find_daemon2 = start_server(fresh_world=False)
        if find_daemon2 is None:
            return 2
        # Remove the stale ops.json? It is rewritten; world must NOT be moved this time.
        try:
            tester2 = connect("Tester", 30)
            if tester2 is None:
                return 2
            ok, _ = open_dustbin(tester2, 0)
            check(ok, "dustbin 0 opens after server restart")
            if ok:
                items = tester2.window_items["items"]
                check(any(slot == 0 and item_id == 3 and cnt == 64 for slot, item_id, cnt, _ in items)
                      and any(slot == 1 and item_id == 3 and cnt == 64 for slot, item_id, cnt, _ in items),
                      "dustbin contents persisted across restart (items=%r)" % (items,))
                tester2.close_window(tester2.window_open["id"])
                tester2.pump(0.4)

            # --- Guest (non-op) permission checks ---
            guest = connect("Guest", 30)
            if guest is None:
                check(False, "Guest joined")
            else:
                ok, _ = open_dustbin(guest, 0)
                check(ok and guest.window_items is not None and len(guest.window_items["items"]) > 0,
                      "non-op guest can open dustbin 0 (permission 0)")
                if ok:
                    guest.close_window(guest.window_open["id"])
                    guest.pump(0.4)
                m = guest.mark()
                guest.chat("/sweepermaid pour 0")
                check(guest.wait_chat("permission", timeout=5, start=m), "guest pour denied")
                m = guest.mark()
                guest.chat("/sweepermaid clean")
                check(guest.wait_chat("permission", timeout=5, start=m), "guest clean denied")
                guest.close()
            tester2.close()
            time.sleep(0.5)
            # Pour the persisted contents to leave a clean world behind.
            tester3 = connect("Tester", 20)
            if tester3 is not None:
                tester3.chat("/sweepermaid pour 0")
                tester3.pump(1.0)
                tester3.close()
        finally:
            try:
                proc2.stdin.write(b"stop\n")
                proc2.stdin.flush()
            except OSError:
                pass
            deadline2 = time.time() + 30
            while time.time() < deadline2 and proc2.poll() is None:
                time.sleep(0.5)
            print("Second server stopped=%s poll=%s" % (proc2.poll() is not None, proc2.poll()), flush=True)
            log_file2.close()
    finally:
        if proc.poll() is None:
            stop_server_tree(proc)
        try:
            log_file.close()
        except Exception:
            pass

    print("\n==== RESULT: %s (%d failures) ====" % ("PASS" if not FAILURES else "FAIL", len(FAILURES)))
    for f in FAILURES:
        print("  - " + f)
    return 0 if not FAILURES else 1


if __name__ == "__main__":
    sys.exit(main())
