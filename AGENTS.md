# Calium geliştirme rehberi

Bu depo Calium Mobile, Android TV ve Windows/Linux PC istemcilerini içerir. Kullanıcıya görünen marka Calium. Paket kimliklerinde ve kaynak yollarında kalan Nuvio adlarını değiştirirken mevcut kurulumların güncellenebilmesini ve saklanan ayarları kontrol et.

## Çalışma alanları

| Alan | Başlangıç dosyaları |
| --- | --- |
| Mobil ve TV | `composeApp/src/commonMain/kotlin/com/nuvio/app`, `androidApp`, `composeApp/src/androidMain` |
| TV arayüzü | `CaliumTvTabs.kt`, `core/ui/CaliumTvWindow.kt`, `features/home/CaliumTvHome.kt`, [TV yönergeleri](docs/tv.md) |
| İçerik ve oynatma | `features/caliumcontent`, `features/details`, `features/player` |
| PC | [Masaüstü rehberi](desktop/AGENTS.md), `desktop/src`, `desktop/web`, `desktop/discord-rpc` |
| Tasarım ve doğrulama | [DESIGN.md](DESIGN.md), [özellik eşliği](docs/platform-parity.md) |

## Değişiklik yaparken

- Önce `git status -sb` ve ilgili modülün testlerini incele. Kullanıcının mevcut değişikliklerini koru.
- TV için cihaz türünü kullan. Büyük ekranlı tabletlerde standart dokunmatik düzen kalır. Ortak bileşenlerde hem kumanda hem dokunma davranışını kontrol et.
- Anime, sezon ve bölüm kimliklerini koru. Dizi bölümünü liste sırasından tahmin etme. Yeni bir dil seçildiğinde önceki dilin önbelleğini gösterme.
- Yeni profilde OpenSubtitles açık, Sadece Ana Hikâye ve Discord paylaşımı kapalı başlar. Saklanmış bir tercihin üzerine varsayılan değer yazma. Yerleşik altyazılar önceliklidir.
- Calium isteklerinin oturum ve adres denetimleri `core/calium` içinde kalır. Günlüklere veya Discord'a medya adresi, çerez, başlık anahtarı ya da özel profil bilgisi yazma. Canlı kullanıcı hesaplarında test verisi oluşturma.
- Metinleri mevcut çeviri kaynaklarına ekle. Eksik veri, çevrimdışı durum, iptal ve yeniden deneme davranışını test et. Güncel kontrol listesindeki eksikleri görünür tut.

## Kontroller ve sürüm

Android için [BUILDING.md](BUILDING.md) içindeki SDK ve JDK sürümlerini kullan. Hedefli testlerden sonra ortak değişiklikler için tam paketi çalıştır.

```sh
./gradlew -Pnuvio.android.distribution=full :composeApp:testAndroidHostTest
./gradlew -Pnuvio.android.distribution=full :androidApp:assembleFullDebug
git diff --check
```

Canlı servis kullanan TV önizlemesinin ayrı komutu [TV rehberinde](docs/tv.md). PC doğrulaması için [desktop/README.md](desktop/README.md) içindeki komutları uygula. Test sonuçlarında fiziksel cihaz, emülatör, sahte sunucu ve çapraz derleme ayrımını belirt.

`main` dalına kod gönderildiğinde imzalı mobil sürüm otomatik yayımlanır. Önizlemeleri çalışma dalında tut. Yayın istenirse sürüm kodunu, değişiklik listesini, hedef dalı ve imzayı doğrula. Derlenmiş dosyaları, imza anahtarlarını ve yerel ayarları Git'e ekleme. Dağıtımda [NOTICE](NOTICE) ve [LICENSE](LICENSE) koşullarını ve bağımlılıkların kaynaklarını incele.

Önizlemeler için [mimariyi](ARCHITECTURE.md), [Linux](docs/linux.md) ve [Windows](docs/windows.md) adımlarını izleyin. TV ve mobil APK görevlerini ayrı Gradle çağrılarında çalıştırın. TV sürümünü yalnızca `androidApp/src/tv/version.properties` üzerinden değiştirin. Çıktıları dala eklemeyin.
