set breakpoint pending on
set debuginfod enabled off
set environment WAYLAND_DEBUG 1
set pagination off
# x86_64 SysV: proxy, opcode, new interface. Match wl_pointer_interface.name
# to avoid depending on private wl_proxy layout or server object numbers.
python
class Pointer(gdb.Breakpoint):
    def stop(self):
        if int(gdb.parse_and_eval("$esi")) != 0 or not int(gdb.parse_and_eval("$rdx")):
            return False
        if gdb.parse_and_eval("*(char **)$rdx").string() == "wl_pointer":
            gdb.write("POINTER REQUEST via " + self.location + "\n")
            gdb.execute("bt 40")
            gdb.execute("info sharedlibrary")
            gdb.execute("info proc mappings")
        return False

for symbol in ("wl_proxy_marshal_flags", "wl_proxy_marshal_constructor_versioned",
               "wl_proxy_marshal_constructor", "wl_proxy_marshal_array_flags"):
    Pointer(symbol)
end
run
