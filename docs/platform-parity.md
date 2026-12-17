# Calium TV ve PC için özellik eşliği

Referanslar [Calium Mobile](https://github.com/quirxsama/calium-mobile-v2/tree/c2152b7489427b097eb370d7ee65ad8585100405) ve [Calium sunucusu](https://github.com/quirxsama/Calium/tree/461400d008c313f9d1c98d9ebd2ae906d276b1c3). Aşağıdaki maddeler kabul testleridir. TV ve PC için sonuçları ayrı kaydedin. Her kayda sürüm kimliği, cihaz, işletim sistemi, giriş yöntemi, gözlenen sonuç ve varsa hata bağlantısını ekleyin. Bir işlevin mobilde çalışması diğer platformlardaki testin yerine geçmez.

## 0.2.0 önizleme envanteri

Bu envanter [mobil kaynakta](../composeApp/src/commonMain/kotlin/com/nuvio/app) erişilebilen Calium akışlarını kapsar. `CaliumShellPolicy`, `RootTabHost` ve `features/settings/CaliumSettingsPolicy.kt` hangi ekranların kullanıcıya açık olduğunu belirler. Depoda kalan Nuvio eklenti, medya sunucusu ve debrid sayfaları bu yüzden hedef listesine dahil edilmedi. TV sütununda “ortak” aynı Kotlin uygulamasını, PC sütununda “web” calium.fun arayüzüne bağımlılığı gösterir. Bu ifadeler kabul testi sonucu değildir. PC sütunu aksi belirtilmedikçe hem Windows hem Linux içindir.

P0 oturum güvenliği, oynatma ve kullanıcı verisi, P1 günlük kullanım, P2 ek akışlar için kalan işleri sıralar.

| Sıra | Mobil işlev ve kaynak (`features/`) | TV ve Google TV | PC’de kalan iş |
| --- | --- | --- | --- |
| P0 | Misafir gezinme, giriş, çıkış, oturum yenileme, avatar ve hesap değişimi (`caliumaccount`) | Ortak. Ekran klavyesi ve oturum sonu odağı denenmeli. | Web. Yeniden başlatma, çerez kalıcılığı ve hesap değiştirme testi. |
| P0 | Geçmiş, izlenme işareti, oynatma konumu, çevrimdışı güncelleme ve çakışma çözümü (`caliumaccount`, `watchprogress`) | Ortak. İki cihazda sırayla bölüm değiştirme testi. | Web. Mobil bölüm anahtarıyla çift yönlü eşitlemeyi doğrula. Yerel dosyayı geçmişe bağlama. |
| P0 | Sezon, bölüm kimliği, film, ses grubu, kalite, kaynak yenileme ve hata kurtarma (`details`, `player`, `streams`) | Ortak. OK, geri ve medya tuşlarıyla gerçek cihaz testi. | Web oynatıcısının kaynak geçişi ile mpv yerel dosya desteğini ayrı doğrula. HDR ve 4K donanım testi gerekli. |
| P0 | Yerleşik ve OpenSubtitles listesi, sürüm, parça, stil ve gecikme (`details`, `player`) | Ortak. Uzun listelerde odak ve tercih kalıcılığı testi. | Detay kartı iki kaynağı listeler. Seçilen harici parçayı web oynatıcısına aktarma eksik. |
| P1 | Vitrin, Top 10, türler, dublaj, arama, katalog ve fragman (`home`, `search`, `catalog`, `trailer`) | TV sıraları ve üst sekmeler. Geri dönüşte kaydırma ve odak testi. | Web. Klavyeyle arama ve dönüşte konum testi. |
| P1 | Dil değişimi, anime adı ve açıklaması, çevrilmiş bölüm başlığı ve özeti (`caliumcontent`, `details`) | Ortak. Uzun ve sağdan sola yazılan metin testi. | Türkçe yerel çubuk, web dili ve eksik çeviri geri dönüşü için eşlik açık. |
| P1 | Favori, özel liste, görünürlük, listeye ekleme ve kütüphane (`caliumaccount`, `library`) | Ortak. Menülerin kumandayla açılıp kapanmasını dene. | Kütüphane kısayolu web sayfasını açar. Liste gizliliğini ikinci hesapla doğrula. |
| P1 | Sadece Ana Hikâye, dolgu, açılış ve kapanış atlama, otomatik sonraki bölüm (`player`, `caliumcontent`) | Ortak. Geçiş ve elle seçilmiş dolgu testi. | Web geçişini ve tercihlerini doğrula. İsteğe bağlı ana hikâye filtresi için bitiş, kapanış sayacı ve elle seçim betik testleri var. Gerçek oynatma bekliyor. |
| P1 | Toplu seçim, sıra, akıllı indirme, kalite ve çevrimdışı oynatma (`downloads`, `player`) | Ortak. Depolama sınırı ve ağ kesintisi testi. | Doğrudan MP4 için tekli indirme ve mpv ile yerel oynatma var. Gerçek kaynak, toplu seçim, akıllı indirme ve yenileme testi açık. |
| P1 | Yayın günü, saat dilimi ve bildirim ayarları (`caliumcalendar`, `caliumnotifications`) | Ortak. TV bildirim izni ve derin bağlantı testi. | Takvim web kısayolu var. Sistem bildirimi ve yönlendirme testi gerekli. |
| P1 | Arkadaş, davet, oda, sohbet, birlikte izleme, eşzamanlama ve odadan ayrılma (`caliumsocial`, `party`) | Ortak. Sanal klavye ve kopma testi. | Web. Aynı bölüm ve konumu iki cihazda doğrula. Yerel mpv oda oynatıcısı değildir. |
| P2 | Genel profil, etkinlik, paylaşılan liste, klip ve yorum (`caliumsocial`, `caliumclips`, `details`) | Ortak. Profil ve klipler arasında kumanda testi. | Web. Gizlilik ve profil geçişi testi. |
| P2 | Harici takip servisi, yetkilendirme, puan ve çakışma çözümü (`caliumtracking`) | Ortak. Harici tarayıcıdan dönüş testi. | Başka kökene gezinme engelli. OAuth akışlarını izinleri genişletmeden değerlendir. |
| P2 | Görünüm, tema, oynatıcı arayüzü, ses, video ve tampon ayarı (`settings`) | Ortak tercihler. Ölçek ve düşük bellek testi. | Yerel çubuk sabit koyu temalı. Profil bazlı tema ve oynatıcı ayarları eksik. |
| P2 | Hakkında, lisanslar ve uygulama güncelleme (`settings`, `updater`) | TV önizlemesi mobil güncelleyiciyi kapatır. | Lisansları paketle, platform paketinden güncelle. Mobil güncelleme kanalını kullanma. |

Yeni profilde OpenSubtitles açık, Sadece Ana Hikâye ve Discord kapalı olmalı. Okunamayan PC tercih dosyası için iki mevcut paylaşım ve altyazı anahtarı güvenli biçimde kapalı kalır. Kayıtlı tercihi test ederken ayrı bir geçici kullanıcı dizini kullanın.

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

## Deneysel Linux ölçümü

17 Aralık 2026, 0.2.0 geliştirme derlemesi, CachyOS x86_64, WebKitGTK 2.54.5 ve yeni XDG dizinleri. İki grafik oturumunda ana sayfa ve araç çubuğu görüntülendi. X11'de ayarlar fareyle açıldı. Özel D-Bus oturumlarında MPRIS `Identity` değeri `Calium PC` olarak okundu ve `PlayPause` çağrısı yanıt verdi. Gerçek video üzerinde medya tuşu etkisi ve fiziksel ekran denenmedi.

| Oturum | Yerel çubuk hazır | İlk web `pageshow` olayı |
| --- | ---: | ---: |
| X11 (Xvfb, DRI3 yok) | 2312 ms | 5722 ms |
| Wayland (Weston 15, Xvfb üzerinde) | 1861 ms | 4940 ms |

`CALIUM_TIMINGS=1` Rust başlatma işlevine girişten itibaren bu iki olayı birer kez ölçer. İlk video karesini veya tam etkileşim süresini ölçmez. X11'de açılıştan sonraki sekiz saniyelik örnekte dört süreç toplamında 988–1432 MiB RSS, toplam CPU kapasitesinin %11,11–19,42'si ve **makinenin tamamında** RTX 2060 kullanımı %21–27 görüldü (`python3 measure.py PID --seconds 8 --nvidia 0`). Paylaşılan bellek birden fazla sayılabilir. Paralel derlemeler, sanal görüntüleme ve ağ yükü nedeniyle bu tekil örnekler karşılaştırmalı performans sonucu değildir. Uzun oynatma testi bekliyor.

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

Beş yeni XDG profiliyle Xvfb açılışlarında çubuk ve pageshow ortancaları 628 ve 4056 ms, en kötü değerler 990 ve 5177 ms oldu. Her profilin ikinci açılışında ortancalar 666 ve 1750 ms, en kötü değerler 870 ve 1855 ms oldu. İşletim sistemi önbelleği temizlenmedi.

Yerel dosya seçicisinden mpv 0.42 başlatıldı. Sentetik çift sesli MKV ile ikinci ses ve ASS, VTT, SRT ayrı ayrı denendi. Üç karelik 3840×2160 HEVC 10-bit BT.2020 PQ örneği NVDEC ile çözüldü, bir kare düştü. Sürekli 4K performansı ve fiziksel HDR çıkışı doğrulanmadı.
