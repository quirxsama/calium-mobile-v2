# Calium PC 0.2.0 • Windows x64 ve Linux x86_64 önizlemesi

[Linux kurulumu](../docs/linux.md) ve [Windows paketleme](../docs/windows.md) ayrı anlatılır. Windows için Windows 10 veya 11 x64, Microsoft Edge WebView2 Runtime ve internet bağlantısı gerekir. Microsoft çalışma zamanı kurulu değilse https://developer.microsoft.com/microsoft-edge/webview2/ adresinden Evergreen sürümünü yükle.

ZIP dosyasını tamamen çıkar. Aynı klasördeki dosyaları birlikte tutarak `Calium.exe` dosyasını aç. Bu önizlemenin Authenticode imzası yoktur. Paketin kaynağını ve SHA-256 değerini kontrol et.

## Kullanım

- Üst çubukta ana sayfa, geri, ileri, yenile, kütüphane ve yayın takvimi bulunur. Calium hesabını uygulama içindeki calium.fun oturum açma sayfasında kullan.
- F11 tam ekranı açıp kapatır. Ctrl + virgül masaüstü ayarlarını açar. Esc ayarlardan ve tam ekrandan çıkar.
- Discord etkinlik paylaşımı başlangıçta kapalıdır. Discord masaüstü uygulamasını aç, Calium'un üst çubuğunda Discord'a bas, paylaşımı aç ve kaydet. Discord'un etkinlik gizliliği ayarı da paylaşıma izin vermeli. Bot anahtarı gerekmez.
- Oynatma sırasında anime adı, biliniyorsa sezon ve bölüm, başlangıç ve bitiş zamanları yerel Discord uygulamasına iletilir. Duraklatma, bitiş ve kapatma etkinliği temizler. Discord kapalıysa izlemeye devam edebilirsin.
- Anime detayındaki altyazı kartında bölüm seçilebilir. OpenSubtitles açık başlar. Ayarlardan kapatabilirsin. Bu kart kullanılabilir dilleri listeler. Web oynatıcısı şu aşamada kendi sunduğu parçaları oynatır.
- Tercihler Windows kullanıcısı başına `%LOCALAPPDATA%\Calium\desktop.json` dosyasına yazılır. Web oturumu aynı dizindeki WebView2 profilinde kalır. Paylaşılan bilgisayarda önce Discord paylaşımını kapatıp web hesabından çıkış yap.

## Yerel video ve indirme

PATH üzerinde mpv varsa klasör düğmesiyle MKV, WebM, MOV, MP4 ve M4V açılır. mpv 0.42 ile denendi. Ses için `#`, altyazı için `J` kullanın. Aynı dizinde eşleşen ASS, SRT ve VTT dosyaları aranır. Uygulama kapandığında yerel oynatıcı kapanır. Yerel dosya Discord'a veya hesap geçmişine gönderilmez.

Bir bölümün Calium MP4 akışı oynarken İndirmeler düğmesinden **Bu bölümü indir** seçin. Tek seferde bir dosya alınır. Üst sınır 32 GiB. HLS, doğrudan harici kaynak ve oturum gerektiren dosya desteklenmez. İndirmeler aynı işletim sistemi kullanıcısına bağlıdır. Tamamlanan bölümleri ağsız açabilir veya iki adımda silebilirsiniz. Uygulama zorla kapatılırsa yarım .part dosyası kalabilir.

Sadece Ana Hikâye kapalı başlar. Etkinse desteklenen web oynatıcı geçişinde doğrulanmış dolgu bölümleri atlanır. Elle seçilen bölüm açılır. Discord açıkken bölüm adı, doğrulanmış genel afiş ve anime sayfası bağlantısı da gösterilebilir.

## Kapsam

Pencere, menü komutları, yerel tercihler ve Discord IPC Rust ile çalışır. Katalog, oturum ve video deneyimini Calium web sürümü sağlar. Harici pencereler ve başka kökenlere üst düzey gezinme engellidir. Bu nedenle bazı üçüncü tarafla giriş akışları kullanılamayabilir. Bu önizlemede masaüstü araç çubuğu Türkçedir. Çevrimdışı bölüm indirme, mobil oynatıcının tüm özellikleri ve 30 dil için tam eşlik henüz doğrulanmadı.

## Derleme ve test

Kaynak deposu https://github.com/quirxsama/calium-mobile-v2/tree/calium/tv-pc/desktop

Windows'ta Rust stable 1.92 veya üstü, MSVC C++ Build Tools, Windows SDK, NSIS 3 ve Python 3 gerekir. Komutları `desktop` dizininde çalıştır.

```sh
cargo test --locked
cargo test --locked --manifest-path discord-rpc/Cargo.toml
cargo build --locked --release --target x86_64-pc-windows-msvc
python package.py --installer
```

Linux üzerinde Rust hedefini `rustup target add x86_64-pc-windows-gnu` ile kur. MinGW-w64 x64 derleyicisi ve windres PATH içinde olmalı. `python3 package.py --target x86_64-pc-windows-gnu` komutu ZIP paketini `target/packages` dizinine yazar.

Web katmanı testleri için Node.js 22 veya üzeri ve Playwright Chromium kullan. `npm install --no-save --no-package-lock playwright`, `npx playwright install chromium` ve `node --test --test-concurrency=1 tests/*.mjs` komutlarını çalıştır. Yerel Chromium yolu `CHROMIUM_PATH` ile belirtilebilir. Playwright eksikse tarayıcı testleri atlanır.

## Dağıtım

Kaynak kodu GPL-3.0 kapsamındadır. Simge, Calium deposundaki `public/icons/icon_256x256.ico` dosyasından gelir. Microsoft WebView2 SDK 1.0.3800.47 yükleyicisi için lisans ve bildirimler `licenses` klasöründedir. Çalışma zamanı ayrı kurulur.

## Performans ölçümü

Geliştirici için kaynak depodaki `measure.py` çalışan uygulamayı ve WebView2 dahil alt süreçlerini saniyede bir örnekler. Windows Görev Yöneticisi'nde Calium.exe işlem kimliğini bul. Örnekteki 1234 yerine bu sayıyı kullan.

```powershell
python -m pip install psutil
python measure.py 1234 --seconds 600 > playback.csv
```

CSV geçen saniyeyi, süreç sayısını, toplam işlemci kapasitesinin kullanılan yüzdesini ve süreçlerin çalışma kümesi toplamını MiB olarak içerir. Paylaşılan bellek birden fazla kez sayılabilir. İki örnek arasında kapanan süreçlerin işlemci süresi eksik kalabilir. Boşta, aynı bölümü oynatırken ve bölüm değişimlerinde ayrı ölçüm al. Aynı donanımda Discord kapalı ve açık sonuçlarını karşılaştır. İlk kare, GPU ve atlanan kareler ayrı ölçülür.
