# TK Dosya Yöneticisi 1.0.0

Bağımsız, mavi temalı Android dosya yöneticisi. Kotlin, Jetpack Compose ve Material 3; minimum Android 8 (API 26). Bu bir **geliştirme önizlemesidir**; henüz yayınlanmamıştır.

## İlk aşamada uygulananlar

- Android sistem izinlerine bağlı dahili depolama ve algılanabilen harici depolama; ayrı izin ekranı.
- Dosya/klasör listesi, uzun basarak çoklu seçim, klasör oluşturma, yeniden adlandırma, kopyalama, aynı depolamada güvenli taşıma, paylaşma ve harici açma.
- Dosya türüne göre renk ve uzantı simgeleri, resim küçük önizlemeleri; liste/ızgara, sıralama, gizli öğeler ve favoriler.
- Tüm erişilebilir depolamada alt klasörleri tarayan uzantı veya isim araması; en çok 5000 sonuç.
- ZIP oluşturma ve ayrı klasöre çıkartma. Orijinal dosyalar korunur. Çakışma halinde üzerine yazılmaz. ZIP yol geçişi ve aşırı açılmış boyuta karşı sınırlar.
- Geri dönüşüm kutusu (uygulama üzerinden güvenle taşınan öğeler), orijinal konuma geri yükleme, onaylı kalıcı silme, varsayılan kapalı otomatik temizleme, gün/saat ve süre seçimi. Android arka plan zamanlaması kesin saat garantisi vermez.
- Depolama analizi ve otomatik cihaz bilgileri; doğrulanamayan fiziksel direnç müdahalesi/uyumluluğu belirsiz gösterilir.
- TK Galeri (erişilebilir resimler, küçük resim ve yakınlaştırma), döndürme/aynalama, ayrı ve örneklenmiş çözünürlükte JPEG kopya kaydetme, desteklenen başlatıcıda ana ekran kısayolu.
- Açık/koyu/sistem teması. Reklam ve ücretli API yok.

## Geliştirilecek / gerçek cihaz doğrulaması gerekenler

- Shizuku ve varsa root ile isteğe bağlı, yetki ve cihaz durumuna uygun gelişmiş erişim: bu yapı yalnız Shizuku kurulumunu algılar. Android/data ve OBB için izin atlatma yok.
- Dosya erişiminin SAF ve çıkarılabilir depolama sağlayıcıları ile genişletilmesi, kısmi izin modu; sistem klasörleri ve üreticiye özgü izinler.
- Çapraz depolamada doğrulamalı taşıma, güvenli çakışma seçimleri, tam işlem ilerlemesi/iptal/geri al, kalıcı arama indeksi, daha ayrıntılı filtreler.
- Şifreli ZIP ve RAR/7Z/TAR, arşiv önizleme, dosya bütünlük doğrulaması, çift panel, güvenli kasa, gelişmiş uygulama yöneticisi.
- TK Galeri albümler/favoriler, tam çözünürlükte düzenleme, kırpma ve filtreler; lisansa uygun cihaz içi AI modelleri (nesne/arka plan/gökyüzü kaldırma ve değiştirme). Şu anda AI motoru veya indirilebilir model yok; internet izni de yok.
- Otomatik güncelleme kontrolü için sahibinin erişilebilir bir sürüm manifesti belirlemesi gerekir. Özel depoya erişim anahtarı APK'ya gömülmez.
- Ekran ve gerçek cihaz uyumluluğu; emülatör kullanılmayacak.

## Derleme

GitHub Actions `Android APK` ana daldaki kaynak değişikliklerinde veya elle çalışır. JDK 17, Gradle 8.9, Android SDK 35. Dosya motoru için cihaz gerektirmeyen testler, debug APK ve lint çalıştırılır. Yalnız Actions artifact yüklenir, Release oluşturulmaz. Özel GitHub deposunda ücretsiz dakika/depolama sınırlarını kontrol edin; ek ücretli kota açmayın.

Yerel test:
```bash
bash tests/run.sh
```

Yerel Android derleme (JDK/Gradle/SDK kuruluysa):
```bash
gradle :app:assembleDebug :app:lintDebug
```

## Kalıcı imza

Debug APK yalnız test içindir. Gerçek dağıtım için sahibi bir defa kendi kalıcı JKS anahtarını güvenli yerde oluşturup yedeklemelidir. JKS ve parolalar **depoya, APK'ya veya sohbete yazılmamalı**. GitHub Actions Secrets bölümünde aşağıdaki alanlar bulunursa imzalı release APK da üretilir:

- `TK_KEYSTORE_B64`: JKS dosyasının base64 kodlaması
- `TK_STORE_PASSWORD`
- `TK_KEY_ALIAS`
- `TK_KEY_PASSWORD`

Aynı anahtar sonraki tüm sürümlerde korunmalıdır. Bu aşamada anahtar oluşturulmamış ve secrets ayarlanmamıştır. Yayınlama kararı ve yetkisi yalnız depo sahibinindir.

## Build 3 geliştirme paketi

- Galeri: ilk ekran **Tüm resimler**, gerçek klasörlere göre **Albümler**, ortak dosya favorilerinden **Favoriler**. Albüm oluşturma (Pictures altında gerçek klasör), seçili resimleri albüme taşıma. Erişilebilir tüm resim uzantıları taranır; korumalı alanlar, geri dönüşüm kutusu ve kapalı gizli alanlar kapsam dışı. Bazı formatların önizlemesi cihazın kod çözücüsüne bağlıdır.
- Galeri: kırpma, döndürme, ayna, renk düzenleme, filtre, geri alma, yerel fırça ile küçük nesne doldurma, altı gökyüzü efekti (otomatik renk seçimi veya fırça maskesi), cihazda çalışan ML Kit portre ayırma. Nesne silgisi ve gökyüzü üretken yapay zekâ **değildir**; büyük nesneler için görsel kalite sınırlı. Orijinal korunur; en fazla 2048 pikselde örneklenmiş JPG/PNG kopya kaydedilir. Portre modeli APK ile gelir; fotoğraflar bir AI sunucusuna yüklenmez. Ücretli API anahtarı yok.
- Gelişmiş erişim: normal izin, Shizuku user service, isteğe bağlı mevcut root, cihaz içi kablosuz ADB (Android 11+, açık eşleştirme). ADB yalnız 127.0.0.1'e bağlanır, eşleştirme kodu saklanmaz, kimlik yerel Android Keystore anahtarıyla şifrelenir. İnternet izni yalnız yerel ADB bağlantısı için uygulama düzeyinde eklenmiştir; üçüncü taraf SDK'ların kendi veri uygulamaları ayrıca incelenmelidir.
- Gelişmiş alan şu anda yalnız dahili ortak Android/data ve Android/obb listesi ve tek dosya kopyalama (İndirilenler'e/İndirilenler'den); çakışmada durur, kaynak dosyayı silmez. Sistem/özel uygulama dosyası, gelişmiş alanda silme/taşıma, uzak cihaz, serbest shell komutu yok. Android sürümü ve üretici kısıtları nedeniyle erişim garanti edilmez.
- Kablosuz ADB ve gerçek root/Shizuku işlemleri fiziksel cihazda denenmemiş deneysel modüllerdir. Kullanıcı bağlantıyı iş sonunda kapatmalıdır. Özellikle OBB üzerinde gerçek kullanım öncesi kendi dosyanızın yedeği ile test edin.
- Cihaz bilgileri ve depolama analizi sağ üst menüde.

### Build 3 bağımlılıkları

Shizuku API (MIT), libadb-android 3.1.1 (Apache-2.0 veya GPL-3.0-or-later; bağımlılık lisansları dahil dağıtım öncesi doğrulama gerekli), Conscrypt ve Bouncy Castle, Google ML Kit Selfie Segmentation (paketlenmiş model). LibADB upstream güvenlik denetimi yapılmadığını belirtir; bu nedenle gelişmiş erişim deneyseldir ve yalnız bu cihaza/kısıtlı görevlerde açılır. ML Kit portre modeli generik nesne-gökyüzü segmentasyonu değildir.
