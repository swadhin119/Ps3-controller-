"""
DBC14 Controller - PC receiver

Receives button / stick events from the Android "DBC14 Controller" app and
turns them into a virtual Xbox 360 controller (via ViGEmBus), which
Don Bradman Cricket 14 detects like a real gamepad.

USB mode: the phone connects to 127.0.0.1 and this program runs
`adb reverse tcp:7714 tcp:7714` so the connection travels over the USB cable.
"""

import os
import queue
import shutil
import socket
import subprocess
import sys
import threading
import time
import tkinter as tk
from tkinter import scrolledtext

PORT = 7714
APP_TITLE = "DBC14 Controller - PC"

try:
    import vgamepad as vg
    VG_ERROR = None
except Exception as exc:  # ViGEmBus driver missing or not Windows
    vg = None
    VG_ERROR = exc


BUTTONS = {}
if vg is not None:
    B = vg.XUSB_BUTTON
    BUTTONS = {
        "A": B.XUSB_GAMEPAD_A,
        "B": B.XUSB_GAMEPAD_B,
        "X": B.XUSB_GAMEPAD_X,
        "Y": B.XUSB_GAMEPAD_Y,
        "LB": B.XUSB_GAMEPAD_LEFT_SHOULDER,
        "RB": B.XUSB_GAMEPAD_RIGHT_SHOULDER,
        "BACK": B.XUSB_GAMEPAD_BACK,
        "START": B.XUSB_GAMEPAD_START,
        "LS": B.XUSB_GAMEPAD_LEFT_THUMB,
        "RS": B.XUSB_GAMEPAD_RIGHT_THUMB,
        "UP": B.XUSB_GAMEPAD_DPAD_UP,
        "DOWN": B.XUSB_GAMEPAD_DPAD_DOWN,
        "LEFT": B.XUSB_GAMEPAD_DPAD_LEFT,
        "RIGHT": B.XUSB_GAMEPAD_DPAD_RIGHT,
    }


def app_dir():
    if getattr(sys, "frozen", False):
        return os.path.dirname(sys.executable)
    return os.path.dirname(os.path.abspath(__file__))


def find_adb():
    for name in ("adb.exe", "adb"):
        for folder in (app_dir(), os.path.join(app_dir(), "platform-tools")):
            p = os.path.join(folder, name)
            if os.path.isfile(p):
                return p
    return shutil.which("adb")


def run_quiet(args, timeout=8):
    kw = {}
    if os.name == "nt":
        kw["creationflags"] = 0x08000000  # CREATE_NO_WINDOW
    r = subprocess.run(args, capture_output=True, text=True, timeout=timeout, **kw)
    return r.returncode, (r.stdout + r.stderr).strip()


def local_ips():
    ips = set()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ips.add(info[4][0])
    except Exception:
        pass
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ips.add(s.getsockname()[0])
        s.close()
    except Exception:
        pass
    ips.discard("127.0.0.1")
    return sorted(ips)


class Pad:
    """Wraps the virtual Xbox 360 controller."""

    def __init__(self):
        self.gp = vg.VX360Gamepad() if vg is not None else None

    def handle(self, line):
        parts = line.split()
        if not parts or self.gp is None:
            return
        cmd = parts[0]
        gp = self.gp
        if cmd == "B" and len(parts) == 3:
            btn = BUTTONS.get(parts[1])
            if btn is None:
                return
            if parts[2] == "1":
                gp.press_button(button=btn)
            else:
                gp.release_button(button=btn)
        elif cmd == "T" and len(parts) == 3:
            v = max(0, min(255, int(parts[2])))
            if parts[1] == "L":
                gp.left_trigger(value=v)
            else:
                gp.right_trigger(value=v)
        elif cmd == "S" and len(parts) == 4:
            x = max(-1.0, min(1.0, float(parts[2])))
            y = max(-1.0, min(1.0, float(parts[3])))
            if parts[1] == "L":
                gp.left_joystick_float(x_value_float=x, y_value_float=y)
            else:
                gp.right_joystick_float(x_value_float=x, y_value_float=y)
        elif cmd == "RESET":
            gp.reset()
        else:
            return
        self.dirty = True

    def flush(self):
        """Send all changes from one network packet to the driver in a single update."""
        if self.gp is not None and getattr(self, "dirty", False):
            self.dirty = False
            self.gp.update()

    def reset(self):
        if self.gp is not None:
            self.gp.reset()
            self.gp.update()


class Server(threading.Thread):
    def __init__(self, pad, log, set_status):
        super().__init__(daemon=True)
        self.pad = pad
        self.log = log
        self.set_status = set_status

    def run(self):
        srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            srv.bind(("0.0.0.0", PORT))
        except OSError as e:
            self.log(f"ERROR: cannot open port {PORT}: {e}")
            return
        srv.listen(1)
        self.log(f"Waiting for phone on port {PORT} ...")
        while True:
            conn, addr = srv.accept()
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            conn.settimeout(5)  # phone pings every second
            self.log(f"Phone connected from {addr[0]}")
            self.set_status(True)
            buf = b""
            try:
                while True:
                    data = conn.recv(4096)
                    if not data:
                        break
                    buf += data
                    while b"\n" in buf:
                        raw, buf = buf.split(b"\n", 1)
                        line = raw.decode("utf-8", "ignore").strip()
                        if line and line != "P" and not line.startswith("HELLO"):
                            try:
                                self.pad.handle(line)
                            except Exception as e:
                                self.log(f"Bad message {line!r}: {e}")
                    self.pad.flush()
            except (socket.timeout, OSError):
                pass
            finally:
                conn.close()
                self.pad.reset()
                self.set_status(False)
                self.log("Phone disconnected - controller released")


class App:
    def __init__(self, root):
        self.root = root
        self.msgs = queue.Queue()
        root.title(APP_TITLE)
        root.geometry("560x460")
        root.configure(bg="#0e3a20")

        tk.Label(root, text="Don Bradman Cricket 14 - Phone Controller", fg="#f0dca0",
                 bg="#0e3a20", font=("Segoe UI", 14, "bold")).pack(pady=(12, 4))

        self.status = tk.Label(root, text="", font=("Segoe UI", 12, "bold"), bg="#0e3a20")
        self.status.pack()
        self._set_status_ui(False)

        self.info = tk.Label(root, justify="left", fg="white", bg="#0e3a20", font=("Consolas", 10))
        self.info.pack(pady=6)

        btns = tk.Frame(root, bg="#0e3a20")
        btns.pack()
        tk.Button(btns, text="Setup USB (adb reverse)", command=self.adb_reverse_async).pack(side="left", padx=4)
        tk.Button(btns, text="Refresh IPs", command=self.refresh_info).pack(side="left", padx=4)

        self.logbox = scrolledtext.ScrolledText(root, height=12, bg="#06210f", fg="#c8f0c8",
                                                font=("Consolas", 9))
        self.logbox.pack(fill="both", expand=True, padx=10, pady=10)

        self.adb = find_adb()
        self.refresh_info()

        if vg is None:
            self.log("ERROR: Virtual controller not available.")
            self.log(f"  {VG_ERROR}")
            self.log("  Install the ViGEmBus driver (see README), then restart this app.")
            self.pad = Pad.__new__(Pad)
            self.pad.gp = None
        else:
            try:
                self.pad = Pad()
                self.log("Virtual Xbox 360 controller created.")
            except Exception as e:
                self.log("ERROR: could not create virtual controller - is ViGEmBus installed?")
                self.log(f"  {e}")
                self.pad = Pad.__new__(Pad)
                self.pad.gp = None

        Server(self.pad, self.log, self.set_status).start()
        threading.Thread(target=self.adb_watch, daemon=True).start()
        root.after(100, self._drain)

    # thread-safe UI helpers
    def log(self, msg):
        self.msgs.put(("log", time.strftime("%H:%M:%S ") + msg))

    def set_status(self, connected):
        self.msgs.put(("status", connected))

    def _drain(self):
        try:
            while True:
                kind, val = self.msgs.get_nowait()
                if kind == "log":
                    self.logbox.insert("end", val + "\n")
                    self.logbox.see("end")
                elif kind == "status":
                    self._set_status_ui(val)
        except queue.Empty:
            pass
        self.root.after(100, self._drain)

    def _set_status_ui(self, connected):
        if connected:
            self.status.config(text="PHONE CONNECTED", fg="#8cf08c")
        else:
            self.status.config(text="Waiting for phone...", fg="#ffb080")

    def refresh_info(self):
        ips = local_ips()
        lines = [f"Port: {PORT}",
                 "USB cable (ADB) mode -> phone IP setting: 127.0.0.1",
                 "USB tethering / Wi-Fi -> phone IP setting: one of:"]
        lines += [f"     {ip}" for ip in ips] or ["     (no network found)"]
        lines.append(f"adb: {self.adb or 'not found (USB-ADB mode disabled)'}")
        self.info.config(text="\n".join(lines))

    def adb_reverse(self, quiet=False):
        if not self.adb:
            if not quiet:
                self.log("adb not found. Put adb.exe next to this program or use USB tethering.")
            return False
        try:
            code, out = run_quiet([self.adb, "devices"])
            devices = [l for l in out.splitlines()[1:] if l.strip().endswith("device")]
            unauthorized = [l for l in out.splitlines()[1:] if "unauthorized" in l]
            if unauthorized and not quiet:
                self.log("Phone found but NOT authorized: accept the 'Allow USB debugging' popup on the phone.")
            if not devices:
                if not quiet:
                    self.log("No phone found over USB. Enable USB debugging and plug in the cable.")
                return False
            code, out = run_quiet([self.adb, "reverse", f"tcp:{PORT}", f"tcp:{PORT}"])
            if code == 0:
                if not quiet:
                    self.log("USB link ready. On the phone press Connect (IP 127.0.0.1).")
                return True
            if not quiet:
                self.log(f"adb reverse failed: {out}")
        except Exception as e:
            if not quiet:
                self.log(f"adb error: {e}")
        return False

    def adb_reverse_async(self):
        threading.Thread(target=self.adb_reverse, daemon=True).start()

    def adb_watch(self):
        """Re-create the USB port forward whenever a phone is (re)plugged."""
        if not self.adb:
            self.log("Tip: adb not found - use USB tethering mode (see README).")
            return
        ok_before = False
        first = True
        while True:
            ok = self.adb_reverse(quiet=not first)
            if ok and not ok_before:
                self.log("Phone detected on USB - port forwarding active.")
            ok_before = ok
            first = False
            time.sleep(4)


def main():
    root = tk.Tk()
    App(root)
    root.mainloop()


if __name__ == "__main__":
    main()
