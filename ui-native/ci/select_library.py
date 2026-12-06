"""Drive the real native window with keyboard events in the isolated Xvfb session."""

import ctypes as c
import sys
import time


def main(keys: list[str]) -> None:
    keep_focus = keys[:1] == ["--keep-focus"]
    if keep_focus:
        keys = keys[1:]
    x11 = c.CDLL("libX11.so.6")
    xtest = c.CDLL("libXtst.so.6")
    display_type = c.c_void_p
    window_type = c.c_ulong
    x11.XOpenDisplay.argtypes = [c.c_char_p]
    x11.XOpenDisplay.restype = display_type
    x11.XDefaultRootWindow.argtypes = [display_type]
    x11.XDefaultRootWindow.restype = window_type
    x11.XQueryTree.argtypes = [
        display_type,
        window_type,
        c.POINTER(window_type),
        c.POINTER(window_type),
        c.POINTER(c.POINTER(window_type)),
        c.POINTER(c.c_uint),
    ]
    x11.XFetchName.argtypes = [display_type, window_type, c.POINTER(c.c_char_p)]
    x11.XFree.argtypes = [c.c_void_p]
    x11.XSetInputFocus.argtypes = [display_type, window_type, c.c_int, c.c_ulong]
    x11.XGetInputFocus.argtypes = [display_type, c.POINTER(window_type), c.POINTER(c.c_int)]
    x11.XStringToKeysym.argtypes = [c.c_char_p]
    x11.XStringToKeysym.restype = c.c_ulong
    x11.XKeysymToKeycode.argtypes = [display_type, c.c_ulong]
    x11.XKeysymToKeycode.restype = c.c_uint
    x11.XAutoRepeatOn.argtypes = [display_type]
    x11.XSync.argtypes = [display_type, c.c_int]
    x11.XCloseDisplay.argtypes = [display_type]
    xtest.XTestFakeKeyEvent.argtypes = [display_type, c.c_uint, c.c_int, c.c_ulong]

    display = x11.XOpenDisplay(None)
    if not display:
        raise RuntimeError("Could not open the Xvfb display.")

    def find_window(parent: int) -> int | None:
        name = c.c_char_p()
        if x11.XFetchName(display, parent, c.byref(name)):
            try:
                if name.value == b"Pythia":
                    return parent
            finally:
                x11.XFree(name)
        root, owner, count = window_type(), window_type(), c.c_uint()
        children = c.POINTER(window_type)()
        if x11.XQueryTree(display, parent, c.byref(root), c.byref(owner), c.byref(children), c.byref(count)):
            try:
                return next((found for index in range(count.value) if (found := find_window(children[index]))), None)
            finally:
                if children:
                    x11.XFree(children)
        return None

    try:
        window = find_window(x11.XDefaultRootWindow(display))
        if window is None:
            raise RuntimeError("Could not find the Pythia window.")
        if not keep_focus:
            x11.XSetInputFocus(display, window, 2, 0)
            x11.XSync(display, 0)
        else:
            focused = window_type()
            revert = c.c_int()
            x11.XGetInputFocus(display, c.byref(focused), c.byref(revert))
            if focused.value in (0, 1, x11.XDefaultRootWindow(display)):
                raise RuntimeError("No application window has keyboard focus.")
        focused_now = window_type()
        revert_now = c.c_int()
        x11.XGetInputFocus(display, c.byref(focused_now), c.byref(revert_now))
        top, top_owner, top_count = window_type(), window_type(), c.c_uint()
        top_children = c.POINTER(window_type)()
        summary = []
        if x11.XQueryTree(
            display,
            x11.XDefaultRootWindow(display),
            c.byref(top),
            c.byref(top_owner),
            c.byref(top_children),
            c.byref(top_count),
        ):
            for index in range(top_count.value):
                shown = c.c_char_p()
                named = x11.XFetchName(display, top_children[index], c.byref(shown))
                summary.append(f"{top_children[index]:#x}={shown.value if named else None!r}")
                if named:
                    x11.XFree(shown)
            if top_children:
                x11.XFree(top_children)
        print(
            f"driver: keys={keys} window={window:#x} focus={focused_now.value:#x} root_children={summary}",
            file=sys.stderr,
            flush=True,
        )
        if any(key.startswith("hold:") for key in keys):
            x11.XAutoRepeatOn(display)
        for key in keys:
            held = key.startswith("hold:")
            symbol = key.removeprefix("hold:")
            code = x11.XKeysymToKeycode(display, x11.XStringToKeysym(symbol.encode("ascii")))
            if not code or not xtest.XTestFakeKeyEvent(display, code, 1, 0):
                raise RuntimeError(f"Could not press {symbol} in Pythia.")
            try:
                if held:
                    x11.XSync(display, 0)
                    time.sleep(1.2)
            finally:
                if not xtest.XTestFakeKeyEvent(display, code, 0, 0):
                    raise RuntimeError(f"Could not release {symbol} in Pythia.")
                x11.XSync(display, 0)
            time.sleep(0.3)
    finally:
        x11.XCloseDisplay(display)


if __name__ == "__main__":
    main(sys.argv[1:])
