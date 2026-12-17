# Calium istemci mimarisi

Mobil ve TV aynı Kotlin Multiplatform veri ve oynatma katmanlarını kullanıyor. Android cihaz türü TV düzenini seçiyor. TV debug varyantı ayrı kimlik ve sürüm taşıyor. Ortak runtime yapılandırması tek Gradle çağrısında üretildiği için mobil ve TV ayrı derleniyor. Hesap, dil, altyazı ve geçmiş sözleşmeleri için [özellik envanterine](docs/platform-parity.md) bakın.

PC'de Tao olay döngüsü iki Wry görünümünü yönetiyor. Windows WebView2 ve Linux WebKitGTK farkları `desktop/src/platform` içinde. Ağ erişimi olmayan gömülü araç çubuğu yerel komutları gönderir. Katalogdan yalnızca kökeni doğrulanmış sınırlı olaylar alınır. Web hesabı ve yerel sistem kullanıcısı ayrı kapsamlar.

- `policy.rs` varsayılanları, tercih geçişini ve ileti doğrulamasını üstlenir. `watch.js` gerçek video olayını bölüm kimliğiyle eşler. Discord ayrı IPC işçisinde çalışır. Linux MPRIS yalnızca oynatma durumunu alır.
- `downloads.rs` kullanıcı isteğiyle seçili Calium MP4 kaynağını arka planda akıtır. URL ve oturum verileri dosya adına girmez. Tamamlanan dosya disk üzerinde anime ve bölüm kimliğiyle bulunur. Web uygulamasının IndexedDB kuyruğundan bağımsızdır.
- `native.rs` yerel dosyayı doğrular ve mpv'yi kabuk olmadan başlatır. Ayrı süreç, WebView dışında donanım çözme ve parça seçimine olanak verir. Gömülü libmpv için render yüzeyi, olay döngüsü, Windows DLL dağıtımı ve oynatma konumu eşitlemesi ayrıca gereklidir.
