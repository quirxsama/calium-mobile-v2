# Calium TV ve PC için özellik eşliği

Referanslar [Calium Mobile](https://github.com/quirxsama/calium-mobile-v2/tree/c2152b7489427b097eb370d7ee65ad8585100405) ve [Calium sunucusu](https://github.com/quirxsama/Calium/tree/461400d008c313f9d1c98d9ebd2ae906d276b1c3). Aşağıdaki maddeler kabul testleridir. TV ve PC için sonuçları ayrı kaydedin. Her kayda sürüm kimliği, cihaz, işletim sistemi, giriş yöntemi, gözlenen sonuç ve varsa hata bağlantısını ekleyin. Bir işlevin mobilde çalışması diğer platformlardaki testin yerine geçmez.

## İlk önizlemelerin kapsamı

| Alan | [Android TV ve Google TV](tv.md) | [Windows x64](../desktop/README.md) |
| --- | --- | --- |
| Uygulama | Mobile 2.6.0 tabanlı, TV modunda farklı düzen açan geliştirme APK’sı | PC 0.1.0, Rust pencere ve ayar yönetimi, WebView2 içinde Calium web uygulaması |
| Gezinme | Üst sekmeler, içerik satırları, kumanda odağı ve medya tuşları | Türkçe araç çubuğu, geri, ileri, yenile, kütüphane, takvim ve tam ekran |
| Hesap ve izleme | Mobildeki profil, ilerleme, detay ve oynatma bileşenleri | Calium web oturumu ve web oynatıcısı. Masaüstü tercihleri Windows kullanıcısına bağlı. |
| Altyazılar | Mobildeki dil listesi ve oynatıcı seçenekleri | Türkçe ve İngilizce detay kartında yerleşik ve OpenSubtitles sonuçları. Harici parçaları oynatıcıya aktarma henüz yok. |
| İndirme ve otomatik geçiş | Mobil bileşenler ortak. Tam kumanda denemesi bekliyor. | Mobil çevrimdışı indirme ve Sadece Ana Hikâye için masaüstü uyarlaması bekliyor. |
| Discord | PC’ye özel | İsteğe bağlı yerel Rich Presence. Gerçek Discord oturumu ile deneme bekliyor. |

Bu sürümde tam özellik eşliği doğrulanmadı. Aşağıdaki hedeflerin bir kısmı sonraki sürümler içindir. TV testleri Compose ve Robolectric üzerinde, PC testleri Rust, yerel IPC ve Chromium üzerinde çalışır. Donanımlı video çözme, gerçek cihaz performansı ve cihazlar arası oturum denemeleri ayrıca yapılır.

## Önce doğrulanacak kullanıcı akışları

| Akış | Deneme | Kabul ölçütü |
|---|---|---|
| Kimlik ve oturum | İlk açılış, oturum açma, yeniden başlatma, çıkış ve ikinci hesapla giriş | Calium adı ve görsel kimliği korunur. Geçmiş, listeler ve profil tercihleri diğer hesaba sızmaz. |
| Keşif | Ana sayfa, arama, tür, Top 10, Türkçe dublaj, yayın takvimi ve detay arasında gidip gelin. | Aynı başlık doğru anime kimliğiyle açılır. Geri dönüşte odak, arama ve kaydırma konumu korunur. |
| Dil | Aynı anime için Türkçe, İngilizce ve Japonca arasında geçin. Çevirisi eksik bir bölüm seçin. | Başlık, açıklama, bölüm adı ve özeti doğru dilden gelir. Çevirisi eksik alan kaynak metnini korur. Oynatma kimliği, ses ve altyazı tercihi değişmez. |
| Altyazılar | Film ve dizide yerleşik kaynak ile OpenSubtitles listesini açın. Sezon değiştirin, kaynağı kapatıp uygulamayı yeniden açın. | Dil ve seçenek sayıları ayrı görünür. Yeni profilde OpenSubtitles açık gelir. Elle kapatıldığında istek yapılmaz. Bir kaynak yavaşsa diğeri kullanılabilir. Yerleşik altyazı önceliği korunur. |
| Oynatma | 4K ve 1080p sunulan bölümde ses grubunu değiştirin. Kaliteyi değiştirin, ileri sarın ve bölüm bitimine gidin. | Seçilen ses grubunun uygun kalitesi oynar. Konum korunur. Açılışı atla, sonraki bölüm ve tam ekran kullanılabilir. |
| Cihazlar arası ilerleme | Mobilde bir bölümü ortasında bırakıp aynı hesapla TV'de açın. Bir sonraki bölüme geçip PC'de kontrol edin. | Doğru bölüm ve konum önerilir. Çevrimdışı kalmış eski bir cihaz yeni kaydı geriye çekmez. |
| Sadece Ana Hikâye | Normal bölüm, iki dolgu ve normal bölüm içeren bir sıra kullanın. Ayarı iki konumda da deneyin. | Varsayılan kapalıdır. Açıldığında otomatik geçiş ve akıllı indirme dolguları atlar. Elle seçilen dolgu bölümü oynar. |
| İndirme | 49, 50 ve 51 bölümlük sezonlarda toplu seçim yapın. Ağ bağlantısını kesin ve yeniden başlatın. | Toplu seçim sezon başına en fazla 50 bölümü kapsar. Elle yapılan seçimler, kalite ve ses tercihi korunur. Tamamlanan içerik çevrimdışı açılır. |
| Kütüphane ve sosyal | Favori ve özel liste oluşturun. Arkadaş davetiyle odaya katılın, duraklatın, sohbet edin ve ayrılın. | Favori ile liste aynı hesapta eşitlenir. Gizli liste başkasına görünmez. Katılımcılar aynı bölümde kalır, ayrıldıktan sonra eski oda oynatıcıyı yönetmez. |
| Ayarlar ve takip | Tema, profil, izlenme işareti, takip servisi, puan, yorum ve bildirim akışlarını deneyin. | Tercihler doğru hesapta saklanır. Harici hizmet çalışmadığında temel katalog ve oynatma kullanılabilir kalır. |

## Platforma özel denemeler

- **Android TV** için yalnızca kumandayı kullanarak başlatıcıdan girişe, aramaya, detaylara, bölüm seçimine ve oynatıcıya gidin. Yön tuşlarında odak görünür olmalı. Açılan menü geri tuşuyla kapanmalı ve odak önceki seçime dönmeli. Uzun bir listede satır değiştirin, medya tuşlarını ve uyku sonrası dönüşü deneyin. Telefon ve tablette dokunma düzenini ayrıca kontrol edin.
- **PC** için klavye ve fareyle arama, tam ekran, pencere boyutlandırma, ses, altyazı ve ileri sarma işlevlerini deneyin. Yazı alanına boşluk girerken video durmamalı. Arka planda ikinci bir ses akışı kalmamalı.
- **Discord Rich Presence** için önce kapalı, sonra kullanıcı izniyle açık durumu deneyin. Discord yokken oynatma sürmeli. Gerçek oynatma başladığında anime, sezon, bölüm ve ilerleme eşleşmeli. Duraklatma, bitiş, çıkış, bölüm yükleme hatası ve özelliğin kapanması eski etkinliği temizlemeli. Discord yeniden açıldığında etkinlik en son oynatılan bölümle devam etmeli. Medya adresi, dosya yolu, oturum belirteci, profil bilgisi ve oda kodu paylaşılmamalı. Canlı doğrulamada Calium'un kendi Discord uygulama kimliğini kullanın.
- **PC performansı** için aynı cihaz, ağ, çözünürlük ve kaynakta ilk açılıştan etkileşime ve oynat komutundan ilk kareye kadar süreyi ölçün. Beş soğuk ve beş sıcak açılışın ortanca ve en kötü değerini kaydedin. On dakikalık oynatmada işlemci, bellek, GPU ve atlanan kareleri, on bölüm değişiminden sonra kalan belleği kaydedin. Web görünümü ve oynatıcı alt süreçlerini toplam maliyete katın. Discord açık ve kapalı sonuçları karşılaştırın.

## Paylaşılan veri ve uyumluluk

| Konu | Kod ve doğrulama |
|---|---|
| İçerik | `https://calium.fun/api/anizium/anime/{id}?externalIds=1&language=en` tam ayrıntıları ister. `summary=1` ana sayfa kartları içindir ve sezonları içermez. Önbellek anahtarında dil bulunmalı. |
| Bölüm kimliği | Web oynatıcısındaki `/izle/{animeId}/{episodeId}` son parçası bölüm kimliğidir. Sezonun `episodes[].ID` değeriyle eşleştirin. `/api/anizium/episode?animeId=…&season=…&episode=…` ise numaraları alır. Mobil anahtar `calium:{animeId}:{season}:{episode}` biçimindedir. Sezonsuz filmde web yolu `film`, kaynak isteği 1×1 olur. |
| İlerleme | `/api/sync/history` için `progress` ve `duration` saniye, `updatedAt` Unix milisaniyesidir. Sunucu kullanıcı ve anime başına en yeni kaydı korur. Yeni bölüm oynatılmadan eski bölümün konumunu yeni kimliğe yazmayın. |
| Oynatıcı | Web sürümündeki `watch-page-client.tsx`, yeni bölüm yüklenirken önceki oynatıcıyı koruyup yolu `pushState` ile değiştirebilir. Discord için yalnızca URL değişimine güvenmeyin. Etkin videonun oynatma olayını doğrulayın. |
| Eşlik açıkları | İncelenen web sürümünün arayüz dilleri `tr` ve `en`. Web oynatıcısı Calium kaynaklarını tüketiyor. Mobilin OpenSubtitles kartı, ana hikâye filtresi ve seçili dile göre ayrıntı isteği için PC'de ayrıca doğrulama gerekir. Mobildeki servisleri kullanmak bu özellikleri kendiliğinden etkinleştirmez. |

## Kaynaklar ve lisans

- [NuvioTV](https://github.com/NuvioMedia/NuvioTV/tree/e52632387e4f3895beaa46cecb34d7741fa301d8) Kotlin, Jetpack Compose, TV Material 3 ve Media3 kullanıyor. [Menü odağı](https://github.com/NuvioMedia/NuvioTV/blob/e52632387e4f3895beaa46cecb34d7741fa301d8/app/src/main/java/com/nuvio/tv/ui/util/DrawerFocusRequesters.kt) için rota anahtarlı eşleme örneği incelendi.
- [NuvioDesktop](https://github.com/NuvioMedia/NuvioDesktop/tree/9419c682c8287af87ab245f067fd972ee87067ad) Kotlin Multiplatform ve Compose tabanlı. [Discord yöneticisi](https://github.com/NuvioMedia/NuvioDesktop/blob/9419c682c8287af87ab245f067fd972ee87067ad/composeApp/src/desktopMain/kotlin/com/nuvio/app/features/discordrpc/DiscordPresenceManager.kt) bağlantı kesilince yeniden deneme ve yinelenen güncellemeleri ayıklama örneği sunuyor.
- Her iki referans proje de GPL-3.0 lisanslıdır. Kod aktarımında kaynak, sürüm, telif ve lisans kayıtlarını koruyun. GPL kapsamındaki ikili dağıtımlarda ilgili kaynak kodunu ve derleme yönergelerini erişilebilir tutun. Calium deposundaki [LICENSE](../LICENSE) ve [NOTICE](../NOTICE) dosyaları mobil kökeni, yerel bağımlılıkları ve görsellerin kaynak durumunu açıklar. Marka, görsel ve Discord uygulama kimliklerini ayrı değerlendirin.
