# Calium PC geliştirme rehberi

[Depo rehberini](../AGENTS.md) ve [PC tasarımını](DESIGN.md) birlikte kullan. Komutların çalışma dizini `desktop`. Hedefler Windows x64 ve Linux x86_64.

## Sorumluluklar

- `src/shell.rs` pencereyi, iki Wry görünümünü, klavye kısayollarını ve Rust olay döngüsünü yönetir. Yerel araç çubuğu `web/toolbar.html` ile ikiliye gömülür. Üst çubuğa ağdan içerik yükleme.
- `src/policy.rs` tercihler ve ileti şemaları için tek doğrulama noktasıdır. Yerel `Control` komutları ile internetten gelen `SiteEvent` olaylarını ayrı tut. Web içeriği ayarları açabilir. Kaydetme yetkisi yalnızca yerel çubuktadır.
- Ana görünümün kökeni `https://calium.fun`. Üst düzey yönlendirmede ve gelen her iletide kökeni doğrula. Yeni bir yönlendirme gerektiğinde yetkisiz köken, alt alan adı, farklı port ve bozuk şema testlerini genişlet.
- `web/watch.js` gerçek video olaylarını dinler. `web/subtitles.js` detay ekranında dil ve sürüm sayılarını gösterir. Site rotaları veya DOM değiştiğinde iki dosyanın test verilerini güncelle. Bölüm kimliği ve bölüm numarasını ayrı tut.
- `discord-rpc` bağımsız bir Rust paketidir. Discord'a yerel IPC ile bağlanır. Yalnızca herkese açık Application ID kullanılır. Discord'un yavaşlaması pencereyi, oynatmayı veya kapanışı süresiz bekletmemeli.

## Gizlilik ve performans

İlk kurulumda Discord kapalı, OpenSubtitles açıktır. Okunamayan tercih dosyasında iki seçeneği de kapalı tut. Kullanıcı paylaşımı kapattığında etkinliği temizle. Discord'a yalnızca doğrulanmış başlık, bilinen sezon ve bölüm, izin verilen genel kapak, Calium detay bağlantısı ve zaman bilgisi ilet. Günlüklerde sayfa içeriği, oturum, medya adresi veya kullanıcı dizini tutma.

Oynatma sırasında 15 saniyelik durum güncellemesi kullanılır. 55 saniye boyunca yenilenmeyen etkinlik Rust tarafında temizlenir. Boştaki olay döngüsünü uyandıran sürekli tarama ekleme. Sayfa veya bölüm değiştiğinde bekleyen istekleri iptal et. Ölçümlerde WebView2 alt süreçlerini dahil et.

## Değişikliği doğrulama

[Kurulum ve paketleme](README.md) adımlarını izle. Kilit dosyalarını koru. Ortak bağımlılık değiştiyse her iki Cargo projesini doğrula.

```sh
cargo fmt --check
cargo fmt --manifest-path discord-rpc/Cargo.toml --check
cargo test --locked
cargo test --locked --manifest-path discord-rpc/Cargo.toml
cargo clippy --locked --all-targets -- -D warnings
cargo clippy --locked --manifest-path discord-rpc/Cargo.toml --all-targets -- -D warnings
node --test --test-concurrency=1 tests/*.mjs
```

Ana makinedeki testler Windows pencere kodunu çalıştırmaz. Dağıtım hedefi için ayrıca `cargo clippy --locked --target x86_64-pc-windows-msvc -- -D warnings` ve sürüm derlemesini çalıştır. MinGW kullanıyorsan hedefi `x86_64-pc-windows-gnu` olarak değiştir. Tarayıcı testlerinin atlanmadığını kontrol et.

WebView2 yükleyicisini güncellerken Microsoft SDK sürümünü, lisansları ve `package.py` içindeki SHA-256 değerini birlikte doğrula. ZIP'i temiz bir dizinde aç. Gerçek Windows ve Discord ile doğrulanan sonuçları [platform kontrol listesine](../docs/platform-parity.md) göre kaydet. Sahte IPC sunucusu ve Chromium sonuçlarını ayrıca belirt.

Platform kodu `src/platform` içindedir. Yerel dosya açma, indirme ve silme yalnızca gömülü çubuktan başlatılır. Yeni bir oynatıcı yolu eklerken `src/native.rs` içindeki dosya ve ağ sınırlarını koruyun. Linux için `linux/appimage.sh` ve [D-Bus testi](../docs/linux.md) çalıştırılır.
