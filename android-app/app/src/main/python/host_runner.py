"""Run the unmodified repository server inside the Android app."""
import os
import sys
import threading
import time

_server = None
_server_thread = None
_server_lock = threading.Lock()
_server_ready = threading.Event()
_server_error = None
_log_file = None
_old_stdout = None
_old_stderr = None


def _run_main(server_module):
    global _server_error, sys
    try:
        server_module.main()
    except BaseException as exc:
        _server_error = repr(exc)
        try:
            if _log_file:
                _log_file.write("\nHOST THREAD ERROR: %s\n" % _server_error)
                _log_file.flush()
        except Exception:
            pass
    finally:
        _server_ready.set()


def start(root, log_path, port=1992):
    global _server, _server_thread, _server_error
    global _log_file, _old_stdout, _old_stderr

    with _server_lock:
        if _server_thread is not None and _server_thread.is_alive():
            return True
        _server = None
        _server_error = None
        _server_ready.clear()

    root = os.path.abspath(root)
    os.makedirs(root, exist_ok=True)
    sys.path.insert(0, os.path.dirname(__file__))

    import serve_1404 as server_module

    _old_stdout, _old_stderr = sys.stdout, sys.stderr
    _log_file = open(log_path, "a", encoding="utf-8", buffering=1)
    sys.stdout = _log_file
    sys.stderr = _log_file

    server_module.ROOT = root
    server_module.LOG = os.path.join(root, "zrm_log.txt")
    server_module.PORT = int(port)
    server_module.lan_ip = lambda: "0.0.0.0"
    sys.argv = ["serve_1404.py", "--ip", "0.0.0.0"]

    original = server_module.Server.serve_forever

    def tracked_serve_forever(instance, *args, **kwargs):
        global _server
        with _server_lock:
            _server = instance
        _server_ready.set()
        return original(instance, *args, **kwargs)

    server_module.Server.serve_forever = tracked_serve_forever
    _server_thread = threading.Thread(
        target=_run_main, args=(server_module,),
        name="PS4Host1404-HTTP", daemon=True
    )
    _server_thread.start()

    if not _server_ready.wait(15):
        raise RuntimeError("Tiempo agotado esperando el servidor HTTP")

    with _server_lock:
        current = _server

    if current is None:
        raise RuntimeError(_server_error or "El servidor terminó antes de abrir el puerto")

    # BaseServer clears this event when serve_forever has actually entered its loop.
    stopped_event = getattr(current, "_BaseServer__is_shut_down", None)
    deadline = time.time() + 5
    while stopped_event is not None and stopped_event.is_set() and time.time() < deadline:
        time.sleep(0.01)

    if stopped_event is not None and stopped_event.is_set():
        raise RuntimeError("El servidor no entró en el bucle de escucha")

    return True


def stop():
    global _server, _server_thread
    with _server_lock:
        current = _server
        thread = _server_thread

    if current is not None:
        current.shutdown()
        current.server_close()

    if thread is not None:
        thread.join(timeout=3)

    with _server_lock:
        _server = None
        _server_thread = None

    global _log_file, _old_stdout, _old_stderr
    if _old_stdout is not None:
        sys.stdout = _old_stdout
    if _old_stderr is not None:
        sys.stderr = _old_stderr
    if _log_file is not None:
        try:
            _log_file.close()
        except Exception:
            pass
    _log_file = None
    return True
