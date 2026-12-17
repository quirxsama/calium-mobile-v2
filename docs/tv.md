# Calium TV 0.2.0 önizlemesi

Android TV ve Google TV için ilk sürüm, Calium Mobile 2.6.0 kodunu kullanır. Sistem televizyon modunu bildirince üst sekmeler, yatay içerik sıraları, beyaz odak çerçevesi ve kumanda kısayolları etkinleşir. Telefon ve tablette mevcut arayüz açılır.

## Kurulum

Android 7.0 veya üzeri gerekir. Canlı sunucuyu kullanan önizleme paketi `com.calium.nuvio.tv.debug` kimliğine sahiptir ve geliştirme anahtarıyla imzalanır. GitHub üzerinden dağıtılan imzalı mobil sürümle yan yana kurulabilir. İki uygulamanın yerel ayarları ve indirmeleri ayrıdır. Aynı kimlikle farklı bir geliştirme anahtarına ait eski bir deneme varsa Android güncellemeyi reddeder.

Televizyondaki dosya yöneticisinden `Calium-tv.apk` dosyasını açın veya bilgisayara bağlı bir test cihazında Android platform araçlarını kullanın.

```sh
adb install -r Calium-tv.apk
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -p com.calium.nuvio.tv.debug
```

## Kumanda

| Tuş | İşlev |
| --- | --- |
| Yön tuşları | Ana sayfada sekme, satır ve kartlar arasında ilerler. |
| OK | Odaktaki sekmeyi veya kartı açar. Oynatma alanı odaktayken oynatır ya da duraklatır. |
| Uzun OK | Destekleyen kartlarda mevcut işlem menüsünü açar. |
| Yukarı veya aşağı | Oynatma alanındayken kontrolleri gösterir. |
| Sol veya sağ | Oynatma alanındayken 10 saniye geri veya ileri sarar. |
| Medya tuşları | Oynatır, duraklatır veya 10 saniye ileri ve geri sarar. |
| Geri | Oynatıcı kontrollerini kapatır. Sonraki geri hareketi mevcut gezinme akışına döner. |

Ana sayfadaki içerik, izleme konumu ve profil verileri mobil uygulamayla aynı servislerden gelir. Detayda yatay eylem şeridi, arama geçmişinde kumanda odağı, kütüphane ve ayarlarda TV yerleşimi kullanılır. Giriş, sosyal ve indirme akışları ortak bileşenlerdir. Üst sekmeye geri dönüş ve oynatıcı panellerindeki odak ayrıca sınanmalıdır. OpenSubtitles ilk kurulumda açıktır ve profil ayarından kapatılabilir.

## Derleme ve kontrol

[JDK 21 ve Android SDK kurulumunu](../BUILDING.md) tamamlayın. Aşağıdaki komutlar depo kökünde çalışır. Canlı sürümde `CALIUM_BACKEND_ORIGIN=live` kullanılır. Yerel denemeler için `fixture` seçeneği bulunur.

```sh
./gradlew -Pnuvio.android.distribution=full -PCALIUM_BACKEND_ORIGIN=live :androidApp:assembleTvDebug
./gradlew -Pnuvio.android.distribution=full :composeApp:testAndroidHostTest --tests '*CaliumTvTest*'
```

Çıktı `androidApp/build/outputs/apk/tv/debug/androidApp-tv-debug.apk` dosyasıdır. `CaliumTvTest` kumandayla sekme ve kart açmayı, ayrıca TV arayüzünün yalnızca kendi penceresinde etkinleşmesini sınar.

## Cihaz kabul denemeleri

1. TV başlatıcısından Calium'u açın. İlk sekmedeki odağın görünür olduğunu kontrol edin.
2. Kumandayla arama ve giriş alanlarına geçin, ekran klavyesini deneyin. Poster açın, bir bölüm seçin ve oynatın.
3. Ses, kalite ve altyazıyı değiştirin. Oynatıcıda OK, yön ve medya tuşlarını kullanın.
4. Geri dönüp izlemeye devam satırını kontrol edin. Uygulamayı kapatıp açın ve konumu doğrulayın.
5. Aynı paketi telefonda açıp mobil gezinmenin korunduğunu doğrulayın.

Bu kontrol listesi fiziksel kumanda, üretici klavyesi ve donanım video çözücüsü için de uygulanmalıdır. Kalan platform kontrolleri [özellik eşliği belgesinde](platform-parity.md) yer alır.

## Sürüm ve oturum

`androidApp/src/tv/version.properties` TV sürümünü tutar. TV paketi Leanback gerektirir ve mobil güncelleyiciyi kullanmaz. TV ve mobil derlemelerini ayrı Gradle çağrılarında yapın. CI çıktısının adı `Calium-tv.apk`. Yerel APK'yı bu adla kopyalayarak kurulum komutlarını kullanabilirsiniz.

Calium sunucusunun incelenen 6f413fb sürümünde tek kullanımlık TV kodu başlatma, telefon onayı ve TV oturumu alma akışı bulunmadı. Mevcut Supabase cihaz bağlantısı Calium oturumu sağlamıyor. QR girişi bu nedenle bekliyor. Normal hesap girişini kullanın.
