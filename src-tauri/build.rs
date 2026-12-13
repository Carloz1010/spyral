fn main() -> Result<(), Box<dyn std::error::Error>> {
    // The Windows resource compiler cannot open an icon whose full path has an apostrophe,
    // and this project lives in one. So it gets a copy from the temporary folder.
    println!("cargo:rerun-if-changed=icons/icon.ico");
    let icon = std::env::temp_dir().join("spyral.ico");
    std::fs::copy("icons/icon.ico", &icon)?;

    let windows = tauri_build::WindowsAttributes::new().window_icon_path(icon);
    tauri_build::try_build(tauri_build::Attributes::new().windows_attributes(windows))?;
    Ok(())
}
