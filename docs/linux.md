# Calium PC 0.2.0 • Linux x86_64

Bu önizlemenin GTK 3 ve WebKitGTK 4.1 kitaplıklarını sistem sağlar. Web video kodekleri için GStreamer good, bad ve libav eklentilerini kurun. AppImage bu kitaplıkları içermez. Daha eski glibc kullanan sistemlerde hedef dağıtımda derleyin. Yerel dosyalar ve masaüstü indirmeleri için PATH üzerinde mpv gerekir.

## Derleme

Rust stable, C derleyicisi, pkg-config, Python 3, curl ve geliştirme başlıkları gerekir. Ubuntu'da `libgtk-3-dev libwebkit2gtk-4.1-dev desktop-file-utils`, Arch'ta `gtk3 webkit2gtk-4.1 base-devel` kullanılır. Depo kökünden başlayın.

```sh
cd desktop
cargo test --locked
cargo test --locked --manifest-path discord-rpc/Cargo.toml
linux/appimage.sh
cd target/packages
chmod +x Calium-PC-0.2.0-linux-x86_64.AppImage
./Calium-PC-0.2.0-linux-x86_64.AppImage
```

FUSE yoksa `--appimage-extract-and-run` ekleyin. Paketleme aracı ve type2-runtime GitHub continuous kanalından indirilir. SHA-256 değişirse betik durur. Yeni girdiyi ve lisansı incelemeden özeti değiştirmeyin. Normal masaüstü kurulumunda `desktop` içinden `linux/install.sh "$HOME/.local"` ikiliyi, simgeyi, lisansları ve başlatıcıyı kurar.

## Oturum ve oynatma

GTK oturumun görüntü sunucusunu seçer. İki oturumun da mevcut olduğu makinelerde `GDK_BACKEND=wayland` veya `GDK_BACKEND=x11` ile ayrı çalıştırın. Ayarlar `$XDG_CONFIG_HOME/calium/desktop.json`, çerezler `$XDG_DATA_HOME/calium/cookies.sqlite`, indirmeler `$XDG_DATA_HOME/calium/downloads` altındadır. Varsayılan kökler sırasıyla `~/.config` ve `~/.local/share`. WebKit ayrıca XDG veri ve önbellek köklerinde `fun.calium.PC` kullanır.

MPRIS adı `org.mpris.MediaPlayer2.Calium`. Oturum veri yolu yoksa uygulama açılır, sistem medya tuşları kullanılamaz. Web oynatıcısı oynat, duraklat, değiştir ve durdur çağrılarına bağlanır. mpv'nin otomatik güvenli donanım seçimi uygun sürücüde VA-API veya NVDEC kullanabilir. VA-API ve fiziksel HDR için cihaz testi bekliyor. [Ölçüm ve sınamalar](platform-parity.md) ayrı kayıtlıdır.

## Diğer paketler

- Arch için `desktop/linux` altında `makepkg` çalıştırın. PKGBUILD, Git'teki `calium/tv-pc` dalını alır. AUR'a gönderilmedi.
- GNOME Platform 51 kurulu x86_64 makinede `desktop` altından `linux/flatpak.sh` çalıştırın. Betik yerel Rust ikilisini çalışma ortamının dinamik yükleyicisiyle kontrol eder ve `target/packages/fun.calium.PC.flatpak` üretir. Bu paket mpv içermediğinden yerel dosya ve yerel indirme denetimleri gizlidir. Ana sistemdeki komutlara erişim verilmez.
- Discord denemesi için yerel ve Flatpak Discord'u ayrı ayrı başlatıp paylaşımı açın. Uygulama soket sahibini kontrol eder. Flatpak paketinde yalnızca iki olası `discord-ipc-0` yolu paylaşılır. Gerçek Discord oturumu doğrulanmadı.

Test için `xvfb-run -a dbus-run-session -- bash tests/linux-smoke.sh target/release/calium-pc` kullanın. Betik geçici XDG alanında yerel çubuğu ve D-Bus çağrılarını sınar.

## Geliştirme performansı

Depo kökünde `scripts/linux-build.sh info` işlemci ve bellek sınırlarını gösterir. `scripts/linux-build.sh test` Rust ve Android testlerini sırayla çalıştırır. Rust testlerinde satır bilgisi korunur ve iki Cargo projesi ortak derleme dizini kullanır. Android derleyicileri aynı JVM'de çalışır. [Kaynak sınırlarını ve komutları](../BUILDING.md#linux-development-profile) makineye göre değiştirebilirsiniz.
