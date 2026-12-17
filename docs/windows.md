# Calium PC 0.2.0 • Windows x64

Windows 10 veya 11, WebView2 Evergreen ve çevrimiçi katalog için internet gerekir. [PC kullanım ve kaynak rehberi](../desktop/README.md) ortak özellikleri açıklar. Yerel video için mpv'yi PATH'e ekleyip uygulamayı yeniden açın.

MSVC C++ araçları, Windows SDK, Rust stable, Python 3 ve NSIS 3 kurun. `makensis.exe` PATH içinde olmalıdır.

```powershell
cd desktop
cargo test --locked
cargo test --locked --manifest-path discord-rpc/Cargo.toml
python package.py --installer
Get-FileHash target/packages/* -Algorithm SHA256
```

ZIP'i boş bir klasöre çıkarıp `Calium.exe` ile çalıştırın. Kurulum EXE'si yönetici yetkisi istemeden kullanıcı program dizinine kurar ve Başlat menüsüne kısayol ekler. Kaldırma işlemi paket içeriğini temizler. Ayarlar, web oturumu ve indirmeler `%LOCALAPPDATA%\Calium` içinde kalır. Portable ZIP de bu kullanıcı verisini kullanır.

Linux'ta MinGW-w64, windres ve NSIS ile `python3 package.py --target x86_64-pc-windows-gnu --installer` kullanılabilir. Çapraz derleme, Windows üzerinde kurulum ve kaldırma testi yerine geçmez. Önizlemelerde Authenticode imzası yoktur. SHA-256 değerlerini derleme çıktısıyla karşılaştırın.
