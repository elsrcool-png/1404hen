"""Android runtime adapter and in-app console for the original 1404hen host."""

import contextlib
import os
import runpy
import threading
import time
import traceback
from collections import deque

_server = None
_server_lock = threading.RLock()
_server_thread = None
_error = ""
_console_lock = threading.Lock()
_console_lines = deque(maxlen=500)
_stop_requested = threading.Event()


class _Console:
    """Capture Python stdout/stderr for the app console and persistent log."""

    def __init__(self, path):
        self.path = path
        os.makedirs(os.path.dirname(path), exist_ok=True)

    def write(self, value):
        if not value:
            return 0
        text = str(value)
        with _console_lock:
            for line in text.splitlines(True):
                _console_lines.append(line.rstrip("\n"))
            with open(self.path, "a", encoding="utf-8") as log:
                log.write(text)
        return len(text)

    def flush(self):
        return None

    def isatty(self):
        return False


def _register_server(server):
    global _server
    with _server_lock:
        _server = server
    print("[host] Socket HTTP enlazado en 0.0.0.0:1992")
    if _stop_requested.is_set():
        threading.Thread(target=server.shutdown, name="1404hen-stop", daemon=True).start()


def _run_server(root):
    global _error, _server
    script = os.path.join(root, "serve_1404.py")
    console = _Console(os.path.join(root, "android_host_console.log"))
    try:
        print("[host] Preparando servidor original…")
        with open(script, "r", encoding="utf-8") as source_file:
            source = source_file.read()

        original = (
            '        with Server(("0.0.0.0", PORT), Handler) as httpd:\n'
            '            httpd.serve_forever()'
        )
        replacement = (
            '        httpd = Server(("0.0.0.0", PORT), Handler)\n'
            '        _ANDROID_STOP_HOOK(httpd)\n'
            '        httpd.serve_forever()'
        )
        if source.count(original) != 1:
            raise RuntimeError(
                "La estructura de serve_1404.py cambió; no se aplicó el control de ciclo de vida."
            )

        patched = source.replace(original, replacement, 1)
        temporary_script = os.path.join(root, "serve_1404_android.py")
        with open(temporary_script, "w", encoding="utf-8") as output_file:
            output_file.write(patched)

        os.chdir(root)
        with contextlib.redirect_stdout(console), contextlib.redirect_stderr(console):
            print("[host] Adaptador Android listo. No se modifican payloads ni scripts del exploit.")
            runpy.run_path(
                temporary_script,
                run_name="__main__",
                init_globals={"_ANDROID_STOP_HOOK": _register_server},
            )
    except BaseException as exc:
        _error = "{}: {}".format(type(exc).__name__, exc)
        console.write("[ERROR] " + _error + "\n")
        console.write(traceback.format_exc())
    finally:
        with _server_lock:
            _server = None
        console.write("[host] Proceso del servidor finalizado.\n")


def start(root):
    """Start one server instance; repeated start requests are idempotent."""
    global _server_thread, _error
    with _server_lock:
        if _server_thread is not None and _server_thread.is_alive():
            return
        _error = ""
        _stop_requested.clear()
        _server_thread = threading.Thread(
            target=_run_server, args=(root,), name="1404hen-http", daemon=True
        )
        _server_thread.start()


def stop():
    """Request shutdown even if startup has not bound the socket yet."""
    global _server, _server_thread
    _stop_requested.set()
    with _server_lock:
        server = _server
        thread = _server_thread
    if server is not None:
        server.shutdown()
        server.server_close()
    if thread is not None and thread is not threading.current_thread():
        thread.join(timeout=5)
    with _server_lock:
        if _server_thread is thread and (thread is None or not thread.is_alive()):
            _server_thread = None
        _server = None


def get_error():
    return _error


def get_console():
    with _console_lock:
        return "\n".join(_console_lines)


def status():
    with _server_lock:
        thread = _server_thread
        server = _server
    return {
        "running": bool(thread and thread.is_alive() and server is not None),
        "error": _error,
    }
