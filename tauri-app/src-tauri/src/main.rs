#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    #[cfg(target_os = "linux")]
    if std::env::var_os("WEBKIT_DISABLE_DMABUF_RENDERER").is_none() {
        // Avoid occasional Wayland/NVIDIA DMABUF glitches in WebKitGTK
        std::env::set_var("WEBKIT_DISABLE_DMABUF_RENDERER", "1");
    }
    softify_tauri_lib::run();
}
