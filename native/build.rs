fn main() {
    // An extension module leaves Python's symbols to the interpreter that
    // loads it; macOS's linker has to be told so.
    pyo3_build_config::add_extension_module_link_args();
    // Where the module finds libonii-windowcast (mytop-project/tracker#1035, 7.3) in the macOS app, where the
    // library is carried beside it. Linux takes it from the system package (libonii-windowcast0.41), and Windows
    // loads onii_windowcast.dll from the program's folder.
    println!("cargo:rerun-if-changed=build.rs");
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("macos") {
        println!("cargo:rustc-link-arg-cdylib=-Wl,-rpath,@loader_path");
        println!("cargo:rustc-link-arg-cdylib=-Wl,-rpath,@loader_path/..");
    }
}
