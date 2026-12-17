# Calium PC arayüzü

Ana görev bir anime bulmak, kaldığın bölümden devam etmek ve oynatmayı kesmeden masaüstü ayarlarına ulaşmak. [Ortak Calium renkleri](../DESIGN.md) pencere açılışından tam ekrana kadar korunur.

## Pencere ve odak

| Durum | Yerleşim | Klavye |
| --- | --- | --- |
| Normal | Başlangıçta 1360 × 840, en az 800 × 540 mantıksal piksel. Üstte 46 piksel araç çubuğu. | Tab sırasıyla düğmelere ulaşır. Ctrl + virgül ayarları açar. |
| Ayarlar | Üst alan toplam 386 piksele çıkar. Katalog ve video altta kalır. Alan daraldığında form kaydırılabilir. | İlk odak Discord anahtarında. Esc veya Vazgeç kaydedilmemiş değişiklikleri siler. |
| Tam ekran | Araç çubuğu gizlenir ve içeriğe pencerenin tamamı ayrılır. | F11 tam ekranı değiştirir. Esc tam ekrandan çıkar. |

Araç çubuğunda soldan sağa Calium, gezinme ve içerik kısayolları gelir. Sağdaki Discord düğmesi paylaşım tercihini metinle gösterir. Bu metin Discord bağlantısının sağlığını bildirmez. Durum bilgisini yalnızca renkle anlatma.

Çubuk zemini `#0E0E12`, ayar yüzeyi `#131317`, ana metin `#F5F5F7` ve ikincil metin `#ACACBA`. Segoe UI veya sistem yazı tipi kullan. Düğmeler en az 32 × 32 piksel, klavye odak çizgisi 2 piksel ve `#FB7185`. Windows ölçeklendirmesi değiştiğinde yerleşimi yeniden hesapla.

## Kullanıcı denetimi

- Discord tercihi kapalı başlar. Kullanıcı neyin paylaşılacağını açmadan önce okuyabilir. Kaydet işlemi tamamlanana kadar son kaydedilen durum çubukta korunur. Yazma hatası formu açık bırakır ve yeniden denemeye izin verir.
- Bir fragman, afiş veya detay sayfası izleme etkinliği oluşturmaz. Gerçek oynatma sırasında bölüm bilgisi doğrulanamadıysa yalnızca başlık ve bilinen süre gösterilir.
- Detay sayfasında yerleşik altyazılar ve OpenSubtitles için iki bağımsız satır bulunur. Seçilen bölüm her iki satırı yeniler. Bir kaynağın hatası diğer sonucu gizlemez. Kartta dil ve sürüm sayısı gösterilir. Parça seçimi oynatıcıda yapılır.

## Kabul denemesi

800 × 540 ve 1360 × 840 boyutlarında, yüzde 100 ve 150 ölçekte klavye ile ayarları aç, değiştir, vazgeç ve tekrar kaydet. Video oynarken tam ekrana girip çık. Ardından Discord'u kapatıp aç ve bölüm değiştir. Videonun yeniden başlamadığını ve eski bölümün etkinliğinin temizlendiğini doğrula. Performansı [platform ölçüm adımlarına](../docs/platform-parity.md) göre kaydet.

## Yerel oynatma

mpv erişilebilir olduğunda çubukta yerel dosya ve İndirmeler eylemleri görünür. İndirme, ayarlarla aynı yükseklikte ayrı bir panel kullanır. İşlem sürerken iptal, tamamlandıktan sonra oynat ve onaylı silme sunulur. Esc paneli kapatır. Discord ve Sadece Ana Hikâye ilk kurulumda kapalıdır. Bölüm adı, genel kapak ve detay bağlantısı yalnızca paylaşım etkinse Discord'a gider.
