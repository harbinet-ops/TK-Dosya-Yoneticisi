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

## Build 4

- Fotoğraf görüntüleyici artık ayrı: paylaş, düzenle, favori, geri dönüşüm, diğer işlemler için erişilebilir simgeler; yakınlaştırma, resimler arasında kaydırma/geçiş. Düzenleme yalnız kalemden açılır; simgeli araçlar, yazı ekleme ve kopya kaydetme. Orijinal değişmez.
- Nesne kaldırma, bulanık komşu piksel ortalaması yerine kaynak görüntüden eşleşen gerçek doku parçalarını kopyalar (yerel yama onarımı, üretken yapay zekâ değil; büyük/karmaşık nesneler için sonuç değişebilir).
- Gökyüzü efektleri seçime ve yoğunluğa göre canlı önizlenir; önce/sonra ve otomatik algılama başarısız olursa fırçayla seçim var. Yerel renk/bulut efekti, gerçek gökyüzü fotoğrafı veya generatif model değil.
- ZIP açarken buraya, arşiv adlı klasöre veya farklı erişilebilir konuma çıkartma; yeni ad, atla veya eski öğeyi geri dönüşüme taşıyarak değiştir. Çıkartma önce hedef depolamada geçici alana yapılır, korumalı yol ve kaynak arşiv değiştirilemez. Birleştirme sırasında hata olursa geri alma denenir; sistem/depolama hataları tam atomiklik garantisi vermez.
- Üst menüde Dosyaları aktar: standart Android tek/çoklu paylaşım seçicisi; cihazda kurulu uygun uygulamalar görüntülenir. Klasörleri önce ZIP yapmak gerekir. Bazı çıkarılabilir depolama yolları mevcut FileProvider kapsamı dışında olabilir.
- FTP sunucu: aynı Wi-Fi IPv4 alt ağında, seçilen klasör, rastgele oturum parolası, pasif veri bağlantısı, varsayılan salt okunur; istenirse yeni dosya/klasör yükleme (üzerine yazma ve silme yok). Düz FTP şifreli değildir; yalnız güvenilen ağlarda kullanın. Ekrandan ayrılınca sunucu kapatılır.
- FTP istemci: Apache Commons Net 3.11.1, FTPS (sistem sertifika doğrulaması ve sunucu adı kontrolü) veya açık onayla FTP; uzak listeleme, dosya yükleme/indirme. Uzak çakışma kontrolü FTP protokolü gereği atomik değildir. Parola kaydedilmez. Yerel dosya üzerine yazılmaz. SFTP değildir.
- Yeni JVM testleri: ZIP hedef/çakışma/korumalı yollar, sentetik doku onarımı, yerel FTP oturum/transfer/erişim sınırı (IPv4 arayüzü varsa). Android cihaz uyumluluğu ve gerçek fotoğraf kalitesi fiziksel cihazda doğrulanmalı. Sanal telefon ve yayınlama yok.

## Build 5 — cihaz içi yapay zekâ nesne kaldırma

- Nesne kaldırma: yeni varsayılan motor MI-GAN (Picsart AI Research, ICCV 2023), resmi ONNX pipeline v2, MIT ağırlıkları. Boyanan alanın çevresini öğrenilmiş GAN modeli ile yeniden üretir; önceki doku kopyalama algoritması artık bu düğmeye bağlı değildir. Seçim haricindeki pikseller (ayarlanabilir kenar payı dışında) korunur. Büyük nesneler ve karmaşık arka planlar gerçekten nasıl göründüğüne göre kontrol edilmelidir; model gerçek gizlenmiş pikselleri bilemez, tahmin eder.
- Otomatik nesne seçimi: Google MagicTouch 512 (Apache-2.0) ile dokunulan nesnenin maskesini hesaplar. Mavi seçim önizlemesi, birden çok nesne seçme, ekleme fırçası, silgi, ayarlanabilir kenar payı, AI öncesi/sonrası, geri al ve orijinali koruyan kopya kaydetme.
- Her iki açık ağırlık değişmeden APK'ya gömülür (34.3 MB toplam model dosyaları, ayrıca ONNX Runtime ve LiteRT). Derleme resmi, sabitlenmiş kaynaklardan SHA-256 doğrulaması ile indirir. Telefon kullanımında internet, API anahtarı, bulut veya ücretli servis yoktur; fotoğraflar yerelde işlenir. APK boyutu ve CPU/bellek kullanımı artar. Aygıt uyumluluğu ve fotoğraf kalitesi fiziksel cihaz denemesi gerektirir.
- Geliştirme öncesi `bash scripts/fetch_ai_models.sh` çalıştırın. Modeller sürüm kontrolüne katılmaz; CI her temiz derlemede doğrular. Model lisansları APK içinde `assets/licenses/` dizininde. Yerel CPU gerçek model duman testi `tests/ai_models_smoke.py` (Python 3.11, NumPy 1.26.4, onnxruntime 1.23.2, tflite-runtime 2.14.0). Android APK + lint ayrıca çalışır, emülatör ve otomatik Release yoktur.
- Ayarlar alt gezinme çubuğundan sağ üst menüye taşındı.

## İlk yayın için release adayı

`Release candidate (no publication)` iş akışı, hiçbir gizli anahtarı GitHub'a aktarmadan release APK oluşturur, release lint ve 16 KB ZIP hizalamasını denetler. Paket yalnız özel Actions artifact olarak hazırlanır. Sahibi aynı uygulamaya ait kalıcı anahtarla çevrimdışı imzalayabilir; SHA-256 sertifika parmak izi ve APK imzası doğrulanmalıdır. Anahtar/parolalar kaynak depoya eklenmez. GitHub Release veya mağaza yayını otomatik yapılmaz. Sonraki otomatik imzalı derlemeler mevcut Android APK iş akışındaki dört Actions Secrets değeriyle yetkilendirilebilir.


## Build 6 — iki işlemci seçeneği ve güncelleme

- Tek yayın, aynı uygulama kimliği, sürüm kodu ve kalıcı imza. **ARM64** APK yalnız 64 bit ARM (arm64-v8a) Android cihazlar; **Universal** APK arm64-v8a / armeabi-v7a / x86 / x86_64 içindir. Her ikisi de Android 8+ gerektirir.
- Release candidate iş akışı iki imzasız APK oluşturur, yerel modelleri, işlemci mimarilerini, release lint ve ZIP hizalamasını kontrol eder; yayınlamaz.
- Yayın sahibi iki APK ile beraber `update.json` dosyasını aynı GitHub Release'e yükler. Etiket örneği `v1.0.0`; dosya adları değişmemelidir. JSON gizli imza anahtarını içermez.
- Uygulama açılışta en çok günde bir kere (ayarlardan kapatılabilir) veya menüden elle, herkese erişilebilir GitHub Latest Release içindeki update.json dosyasını HTTPS ile kontrol eder. Kurulu sürüm kodundan yüksekse cihazın desteklediği ABI'ye göre ARM64 ya da Universal dosyasını seçer. Kullanıcı indirmeyi onaylar, Android normal yükleyicisi imza ve kurulum denetimi yapar. Arka planda gizli kurulum yapılmaz.
- GitHub deposu özel kaldığında halka açık güncelleme kontrolü çalışmaz; depo erişim anahtarı APK içine gömülmez. Yayını ve erişim seçimini yalnız sahibi yapar.
