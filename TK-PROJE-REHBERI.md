# TK Dosya Yöneticisi — proje rehberi

Son kontrol: 28 Aralık 2026. Bu dosya yeni bir geliştirici veya yeni ChatGPT oturumu için başlangıç noktasıdır; kod ve yayınlar ilerledikçe güncelleyin.

## Kimlik ve kaynak
- Sürüm: 1.0.2 · Build 8 · com.tk.dosyoneticisi · Android 8+.
- Depo: [TK-Dosya-Yoneticisi](https://github.com/harbinet-ops/TK-Dosya-Yoneticisi).
- Geliştirmeye başlanacak dal: [`main`](https://github.com/harbinet-ops/TK-Dosya-Yoneticisi/tree/main).
- Resmî dağıtım: [Resmî yayınlar](https://github.com/harbinet-ops/TK-Dosya-Yoneticisi/releases); [son yayın update.json](https://github.com/harbinet-ops/TK-Dosya-Yoneticisi/releases/latest/download/update.json).

## Özellikler
Dosya/klasör işlemleri, arama, arşiv, galeri ve resim düzenleme, cihaz içi AI model altyapısı, depolama ve isteğe bağlı yetkili Shizuku erişimi. Android'in izin sınırlarını korur.

## Güncel durum
Yayın v1.0.2 (Build 8): ARM64 ve Universal ayrı APK, aynı paket ve sürüm. README tarihsel bölümler içerir; güncel Gradle, iş akışı ve Releases bilgilerini kullan.

## Derleme ve doğrulama
Kotlin / Compose / JDK 17 / Gradle 8.9 / SDK 35. `bash tests/run.sh`, `bash scripts/fetch_ai_models.sh`, `gradle --no-daemon :app:assembleRelease :app:lintRelease`; ARM64: `-PtkArm64=true`. Android APK ve Release candidate iş akışları, yayın oluşturmaz.

## Sonraki adımlar / bilinen sınırlar
Gerçek cihazda dosya işlemleri, galeri model performansı ve ARM64/Universal güncelleme doğrulaması. `scripts/generate_update.py` ile gerçek APK boyutu, hash ve imza üzerinden manifest üret; iki mimari için de doğrula. Orijinal dosyaları koruyan işlemler ve Android izinleri zayıflatılmamalı.

## Sürüm, imzalama ve TK Store kuralları
- Mevcut applicationId, kullanıcı verileri ve kalıcı Android imzası korunur. Yeni APK için versionCode artmalıdır; sürüm adı sahibinin sürüm planına göre seçilir.
- JKS/P12, parola, token ve gizli anahtarlar hiçbir zaman Markdown'a, Git geçmişine, APK'ya veya sohbete eklenmez. Mevcut güvenli imza yedeği/Secrets kullanılır; anahtarı tahsis eden kişiyle doğrulamadan yeni anahtar oluşturulmaz.
- APK, paket adı, sürüm, dosya boyutu, SHA-256 ve imza sertifikası doğrulanır. TK Store uyumlu manifest alanları mevcut çalışan update.json ile karşılaştırılır. Geliştirme/test APK'sı resmi güncelleme sayılmaz.
- Releases ve update.json sahibinin açık onayıyla değiştirilir. Kaynak depo ile dağıtım deposunu karıştırma. Canlı yayın, anahtar ve kullanıcı verileri korunur.
- Önce mevcut kaynak ve testleri oku, değişikliği küçük tut, test sonuçlarını gerçekçi raporla. Fiziksel cihaz testini CI testiyle karıştırma. İş akışındaki artifact kota hatasını derleme hatası sayma; yalnızca gerekli arşivleri tut, mevcut yayınları silme.

## Yeni oturumda devam
1. İlgili GitHub hesabına ve kaynak depoya erişim sağlayın.
2. Bu rehberi ve doğru dalın README, Gradle, kaynak kodu ve Actions dosyalarını okuyun. Güncel dal/sürüm ile yayınları tekrar doğrulayın.
3. İstenen geliştirmeyi mevcut proje üzerinde yapın; yeni proje veya paket açmayın. Başarılı test/geliştirme ve kalan sorunları bu dosyaya tarih ile yazın.
