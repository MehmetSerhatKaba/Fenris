<p align="center">
  <img src="assets/logo.png" alt="Fenris logo" width="180">
</p>

<h1 align="center">Fenris</h1>
<p align="center"><b>Kalem destekli Android tablet not uygulaması</b></p>

Sonsuz tuval, basınca duyarlı kalem türleri, tam RGB renk seçici, PDF üzerine
yazma ve iç içe dosya yapısı olan bir not alma uygulaması.

## Ekran Görüntüleri

<p align="center">
  <img src="assets/ekran-dosya-yapisi.jpg" alt="Dosya yapısı" width="220">
  <img src="assets/ekran-pdf-uzerine-yazma.jpg" alt="PDF üzerine yazma" width="220">
  <img src="assets/ekran-arac-cubugu.jpg" alt="Araç çubuğu" width="220">
  <img src="assets/ekran-el-yazisi-tanima.jpg" alt="El yazısını metne çevirme" width="220">
</p>

## Kurulum

1. Android Studio (Ladybug veya üzeri) → **File → Open** → bu klasörü seç.
2. İlk açılışta Gradle sync'i bekle (bağımlılıkları indirir).
3. Tabletini USB ile bağla, **Run** ▶.

Gerekenler: JDK 17, Android SDK 34, minSdk 26 (Android 8.0+).

> Not: `gradlew` dosyaları pakete dahil değil. Android Studio ilk sync'te
> wrapper'ı kendisi indirir. Terminalden derlemek istersen önce
> `gradle wrapper` çalıştır.

## İstediklerin ve nerede karşılandığı

| İstek | Nasıl çalışıyor | Dosya |
|---|---|---|
| 1. Ana ekranda dosya/sayfa, yeni dosya-sayfa, PDF açma | Izgara görünüm + "Yeni" düğmesi (dosya / sayfa / PDF aç) | `ui/HomeScreen.kt` |
| 2. Dosyaların içi de ana ekran gibi | Sınırsız derinlikte ağaç, üstte kırıntı yolu (breadcrumb) | `data/Library.kt` |
| 3. Üstte açılıp kapanan araç çubuğu | Ok tuşuyla katlanır; kapalıyken küçük bir çubuk kalır | `ui/EditorScreen.kt` |
| 4. Çok sayıda kalem türü | 10 tür: kurşun, tükenmez, jel, ince uçlu, dolma, fırça, keçeli, fosforlu, pastel, kesik çizgi | `model/Model.kt`, `ink/StrokeRenderer.kt` |
| 5. Tüm renkler (RGB) | HSV alanı + ton/saydamlık kaydırıcıları + HEX girişi + palet + son kullanılanlar | `ui/ColorPicker.kt` |
| 6. Parmak çizmez, sadece gezer | `MotionEvent.getToolType()` ile kalem/parmak ayrımı; çizim sürerken avuç dokunuşları yok sayılır | `ink/InkCanvasView.kt` |
| 7. Sonsuz sayfa | Sınırsız kaydırma, %8–%1200 yakınlaştırma, kağıt zemini prosedürel çizilir | `ink/InkCanvasView.kt` |

## Kalem davranışları

- **Kurşun kalem** — basınç + eğim (tilt) ile kalınlaşır, taneli doku
- **Tükenmez** — hafif basınç etkisi, düzgün ve tok
- **Dolma kalem** — hızlı çizince incelir, yavaş çizince kalınlaşır
- **Fırça** — basınca çok duyarlı, uçlarda incelir
- **Fosforlu** — yarı saydam, mürekkebin *altına* çizilir (yazıyı kapatmaz)
- **Pastel** — kaba taneli doku
- **Jel / ince uçlu / keçeli / kesik çizgi** — sabit kalınlık

Her kalem türü kendi kalınlık ayarını hatırlar.

## Ek özellikler

- **Silgi**: kısmi silgi (çizginin sadece dokunulan kısmı), çizgi silgisi
  (tüm çizgi), sadece fosforlu silme
- Kaleminin **arka tuşuna basılı tutunca** veya **silgi ucunu** kullanınca
  otomatik silgi moduna geçer
- **Şekiller**: çizgi, ok, dikdörtgen, yuvarlak dikdörtgen, elips, üçgen, yıldız
- **Metin kutuları**: punto ayarı, seçili renkle
- **PDF**: sayfaya PDF gömme (tüm sayfalar alt alta), üzerine el yazısı
- **Kağıt**: düz, kareli, çizgili, noktalı — sonsuz olarak üretilir
- 200 adımlık geri al / ileri al
- 6 saniyede bir ve sayfadan çıkarken otomatik kayıt
- Görünüm konumu ve yakınlaştırma sayfayla birlikte hatırlanır

## Mimari

```
model/Model.kt        veri tipleri (Stroke, InkPoint, PenType, PageDoc…)
data/Library.kt       dosya/sayfa ağacı + JSON kalıcılık (filesDir/inknote)
ink/InkCanvasView.kt  özel View: dokunma yönetimi, sonsuz tuval, önbellek
ink/StrokeRenderer.kt kalem türlerinin çizim motoru
ink/ShapeFactory.kt   şekilleri nokta dizisine çevirir
pdf/PdfCache.kt       PdfRenderer + zoom'a göre kalite kademeli bitmap önbelleği
ui/                   Compose arayüz (ana ekran, editör, renk seçici)
```

**Neden özel View?** Compose'un `pointerInput`'u kalem basıncı/eğimi ve
`getHistorical*` ara noktaları için yeterli değil. Çizim yüzeyi klasik
`View.onTouchEvent` ile yazıldı, arayüzün geri kalanı Compose.

**Performans**: tamamlanan çizgiler ekran boyutunda bir bitmap'e önbelleklenir;
sadece aktif çizgi her karede yeniden çizilir. Kaydırma/yakınlaştırma sırasında
önbellek dönüştürülerek gösterilir, hareket bitince yeniden üretilir.

## Sonraki adımlar (isteğe bağlı)

- `androidx.graphics:graphics-core` ön-tamponlu render ile daha da düşük gecikme
- Sayfa şablonları ve buluta yedekleme

## Son eklenen özellikler

| Özellik | Nasıl çalışıyor | Dosya |
|---|---|---|
| Kalem gecikmesini azaltma | `androidx.input:input-motionprediction` ile bir sonraki nokta tahmin edilir, canlı çizgiye geçici eklenir (kalıcı veriye karışmaz) | `ink/InkCanvasView.kt` |
| Kement (lasso) seçimi | Yeni "Kement" aracı: alan çizip seçim yap, seçilen alana dokunup sürükleyerek taşı, kopyala/sil | `ink/InkCanvasView.kt`, `ui/EditorScreen.kt` |
| PDF olarak dışa aktarma | Araç çubuğundaki paylaş ikonu, sayfa içeriğini (çizgi/metin/gömülü PDF) A4'e bölüp PDF üretir, sistem paylaşım menüsünü açar | `pdf/PdfCache.kt`, `ui/EditorScreen.kt` |
| Ana ekranda önizleme resimleri | Her sayfa kartı, arka planda üretilen küçük bir içerik önizlemesi gösterir (klasörler ikon olarak kalır) | `pdf/PdfCache.kt`, `ui/HomeScreen.kt` |
| Katlanmış araç çubuğu (mini bar) | Kapatılınca sadece aktif araç göstergesi + silgi kısayolu + 3 hızlı renk kalır | `ui/EditorScreen.kt` |
| Kağıt rengi | Kağıt türü panosunda 8 hazır ton (beyaz, krem, gece modu vb.), sayfayla kaydedilir | `model/Model.kt`, `ui/EditorScreen.kt` |

**Not — PDF paylaşımı için manifest değişikliği**: `AndroidManifest.xml`'e bir `FileProvider` tanımı ve `res/xml/file_paths.xml` eklendi; bunlar dokunulmadan kalmalı, aksi halde dışa aktarma çöker.

**Bilinen sınırlamalar**:
- Kement seçim testi basit mesafe/kutu kontrolü kullanıyor; çok karmaşık iç içe şekillerde bazen beklenenden fazla/az öğe seçebilir.
- Kopyalanan öğeler undo geçmişine ayrı ayrı kayıt olarak düşer (tek "geri al" ile tüm kopyalama işlemi geri gitmeyebilir, birkaç kez basmak gerekebilir).
- Ana ekran önizlemeleri her görünüşte yeniden üretiliyor; çok sayıda büyük sayfa olduğunda ilk kaydırmada hafif gecikme olabilir (ileride önbelleklenebilir).

## El yazısını metne çevirme

Kement (lasso) aracıyla el yazısı çizgilerini seçip **"Metne çevir"** butonuna basınca:

1. Google ML Kit Digital Ink Recognition, seçili çizgileri tanır (Türkçe model; ilk kullanımda internetten ~20 MB bir kere iner, sonrasında tamamen cihaz üzerinde ve internetsiz çalışır).
2. Tanınan metin, düzeltebileceğin bir alanla birlikte gösterilir.
3. **7 yazı tipinden** birini seçebilirsin: Sans (Düz), İnce, Orta Kalın, Kalın, Serif (Tırnaklı), Daktilo (Sabit Genişlik), El Yazısı — her biri canlı önizlemeyle gösterilir.
4. Punto ayarlanabilir.
5. Onaylayınca el yazısı silinir, yerine seçilen fontta gerçek metin gelir. Bu işlem geri alınabilir (undo).

**Gerekli değişiklikler** (zaten pakete dahil):
- `app/build.gradle.kts` → `com.google.mlkit:digital-ink-recognition` bağımlılığı
- `AndroidManifest.xml` → `INTERNET` izni (sadece model indirmesi için, tanımanın kendisi internetsiz çalışır)
- Yeni dosya: `ink/HandwritingRecognizer.kt`
- `model/Model.kt` → `TextItem.fontFamily` alanı ve `TextFontFamily` enum'u
- `ink/InkCanvasView.kt` → `replaceSelectionWithText()` fonksiyonu, metin çiziminde font uygulaması
- `ui/EditorScreen.kt` → "Metne çevir" butonu ve font seçim diyaloğu

**Not**: İlk el yazısı tanıma denemesinde tablet internete bağlı olmalı (dil modelini indirmek için). Sonraki kullanımlarda internet gerekmez.
