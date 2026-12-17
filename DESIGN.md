# Calium tasarım sistemi

Bir oturumun temel akışı keşfetmek, doğru bölümü seçmek ve kaldığın yerden devam etmektir. Her ekran geçişinde anime kimliği, bölüm, oynatma konumu ve geçerli profil korunur. Aynı akışın kumanda, dokunma ve klavyeyle nasıl tamamlandığını [özellik tablosunda](docs/platform-parity.md) kontrol et.

## Görsel kimlik

Varsayılan paletin kaynağı `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/ThemeColors.kt` içindeki `Calium` tanımıdır. Kullanıcı temasını destekleyen ekranlar renkleri tema üzerinden alır.

| Kullanım | Değer | Tasarım kararı |
| --- | --- | --- |
| Ana zemin | `#0A0A0C` | Afiş ve video renklerine öncelik ver. |
| Yükseltilmiş yüzey | `#131317` | Gezinme ve ayar yüzeylerini ayır. |
| Kart | `#1B1C22` | Birlikte okunan bilgileri grupla. |
| Ana vurgu | `#F43F5E` | Seçili sekme ve birincil eylemi işaretle. |
| Koyu vurgu | `#E11D48` | Basılı durum ve geçiş tonlarında kullan. |
| Açık vurgu | `#FB7185` | PC kontrollerinde klavye odağı ve durum göstergesi. |

Başlık ile ilk eylemi aynı görüş alanında tut. Logo farklı dildeki başlığı örttüğünde çevrilmiş metin önceliklidir. Dolgu işareti, ilerleme, seçim ve hata bilgilerine metin veya simge eşlik eder. Oynatıcı kontrolleri altyazı alanını gölgelememelidir.

## Mobil

Dokunma hedeflerinde en az 48 dp alan bırak. Altyazı kartında yerleşik ve topluluk sonuçlarını ayrı satırlara koy. Dil adından sonra farklı sürümlerin sayısını göster. Bir kaynağın yüklenmesi veya hatası diğer satırı kapatmamalı. Bölüm seçimi izleme geçmişini değiştirmez.

## Android TV

- Üst sekmelerden aşağı yön tuşuyla içeriğe geçilir. Satırların yatay, sayfanın dikey kayması beklenir. Görsel odak ve seçili sekme ayrı durumlardır.
- Ana akışta 36 dp yatay kenar payı, 10 dp kart yarıçapı, 386 × 166 dp vitrin ve 120 × 174 dp afiş kullanılır. Odak çizgisi kırpılmayacak kadar boşluk bırak.
- Beyaz odak çizgisinin altındaki koyu dış çizgi parlak afişlerde görünürlüğü korur. Yükleme, boş liste ve hata durumlarında da kumandayla ulaşılabilen bir hedef bulunsun.
- Uzun bölüm başlıklarını, Türkçe ve sağdan sola dilleri, 720p ve 1080p ekranları kumandayla gözden geçir. Sırf odak geldiği için video başlatma.

## Windows ve Linux PC

[Masaüstü tasarımı](desktop/DESIGN.md) pencere düzenini ve Discord paylaşımını tanımlar. Kullanıcı, web hesabından bağımsız masaüstü tercihlerini açıkça görebilmeli. Bir yerel uygulamanın çalışmaması oynatmayı kesmemeli.

## İlk sürüm için kontrol

Boş ve dolu kütüphane, oturum açma, bir filme başlama, sezon değiştirme, tam ekrandan çıkma, ağ kesintisi ve ayarların yeniden açılışta korunmasını dene. Otomatik testten ayrı olarak çalışılan cihazı ve elle denenmeyen akışları kaydet.

TV detayında oynat ve ikincil eylemler etiketleriyle aynı yatay sırada yer alır. Kütüphane ve aramada seçili kart kaydırma sonrasında da görünür olmalı. PC'de İndirmeler paneli ağ kesildiğinde de yerel dosyalara erişim sağlar. Silme için ikinci bir onay gerekir.
