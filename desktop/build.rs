fn main() {
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        println!("cargo:rerun-if-changed=calium.ico");
        winresource::WindowsResource::new()
            .set_icon("calium.ico")
            .set("ProductName", "Calium PC")
            .set("FileDescription", "Calium PC")
            .set("OriginalFilename", "Calium.exe")
            .compile()
            .expect("Windows application icon");
    }
}
