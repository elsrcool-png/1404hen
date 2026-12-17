"""Android lifecycle adapter for the unmodified 1404hen HTTP host."""

import os
import runpy
import threading

_server = None
_server_lock = threading.Lock()
_server_thread = None
_error = None


def _register_server(server):
    global _server
    with _server_lock:
        _server = server


def _run_server(root):
    global _error
    script = os.path.join(root, "serve_1404.py")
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
    if original not in source:
        _error = "Unsupported serve_1404.py layout: lifecycle hook not found"
        return

    patched = source.replace(original, replacement, 1)
    temporary_script = os.path.join(root, "serve_1404_android.py")
    with open(temporary_script, "w", encoding="utf-8") as output_file:
        output_file.write(patched)

    os.chdir(root)
    runpy.run_path(
        temporary_script,
        run_name="__main__",
        init_globals={"_ANDROID_STOP_HOOK": _register_server},
    )


def start(root):
    """Start the original server on a daemon Python thread."""
    global _server_thread, _error
    if _server_thread is not None and _server_thread.is_alive():
        return
    _error = None
    _server_thread = threading.Thread(
        target=_run_server, args=(root,), name="1404hen-http", daemon=True
    )
    _server_thread.start()


def stop():
    """Stop the embedded HTTP server cleanly."""
    global _server, _server_thread
    with _server_lock:
        server = _server
    if server is not None:
        server.shutdown()
        server.server_close()
    _server = None
    _server_thread = None


def status():
    return {"running": bool(_server_thread and _server_thread.is_alive()),
            "error": _error}
