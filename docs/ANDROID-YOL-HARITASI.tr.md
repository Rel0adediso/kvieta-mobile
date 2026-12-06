# Kvieta Android ürün ve geliştirme planı

2 Aralık 2026 · Önerilen kapsam · Başlangıç sürümleri Android Alpha 1.4 ve Windows 1.0.1

Kod değişiklikleri, veri geçişleri ve test sırası [teknik uygulama planında](ANDROID-UYGULAMA-PLANI.tr.md) yer alıyor.

**İlk hedef, Kvieta’yı yükleyen kişinin bilgisayar eşleştirmeden telefonda bir odak oturumu tamamlayabilmesi.** Windows kullanan kişi mevcut eşleşmesiyle PC’sini izleyip yönetebilsin. İki cihazı birlikte kullanan kişi zamanla aynı hedefi ve rutini cihazlar arasında sürdürebilsin. Önceki Android planı PC eşlikçisine odaklanıyordu. Telefonun kendi kullanımını ölçmek ve yönetmek yeni nesil için önerilen kapsam genişlemesidir. [Önceki kapsam](../V1%20RELEASE.md#71-ürün-sınırı)

## Bugün elimizde ne var?

| Alan | Alpha 1.4’teki karşılığı | Ürün açısından açık kalan konu |
|---|---|---|
| Başlangıç ve bağlantı | QR tarama veya davet metniyle tek PC eşleşmesi, yerel HTTPS veya şifreli relay, son PC özetini saklama | İlk ekran eşleştirmeye yönlendiriyor. İkinci bilgisayar eklemek mevcut eşleşmeyi değiştirmeyi gerektiriyor. |
| PC kullanımı | Bugün, Uygulamalar, Web Koruması, Raporlar ve Planım. Kullanılan ve kalan süre, saatlik dağılım, haftalık özet, uygulama listesi ve PC’den gelirse kalan odak süresi | Verinin kaynağı PC. Android telefonun kendi kullanım geçmişi, rutini ve bağımsız odak oturumu yeni geliştirme gerektiriyor. |
| PC yönetimi | Yetki ve moda göre oturumu kilitleme, mola, devam, haftalık plan, uygulama kuralları, Web Guard ve SafeSearch | Oturum komutu relay’e ulaştığında Android başarı mesajı verebiliyor. Bunun PC’de görülen sonuçla eşleşmesi gerekiyor. |
| Aile | Bekleyen ek süre talebi, dakika seçimi, kabul veya ret. Aile planı, uygulama ve web kurallarında eşleşmiş Guardian ve PIN ile yetkilendirme | Bildirim genel uygulama ekranını açıyor. Mevcut özet son talebi taşıyor. Kalıcı talep geçmişi ve birden fazla kişi ayrı geliştirme gerektiriyor. |
| Telefon özellikleri | Durum widget’ı, bildirim izni, Firebase mesajı ve dönemsel arka plan kontrolü, cihaz doğrulaması, açık/koyu görünüm, sürüm kontrolü | Widget önbellekteki eski veri işaretine bakıyor. Aradan geçen süre, uygulama kapalıyken bildirim teslimi ve ilk eşleştirmeden sonra bildirim kaydı saha kabulüne girmeli. Dil kodda Türkçeye sabitlenmiş. |
| Dağıtım ve kanıt | Android 8+ için Kotlin ve Compose uygulaması. Alpha 1.4 imzalı APK olarak yayımlandı. Ana dalda etiket sonrasındaki değişiklikler yayın iş akışı ve bir UI testiyle ilgili | Android README’lerinin indirme başlıkları 1.3’e gidiyor. 1.3 ve öncesinden 1.4’e geçiş eski uygulamayı kaldırıp yeniden eşleştirmeyi gerektiriyor. Sonraki yükseltmede 1.4 eşleşmesinin korunması test edilmeli. |

Önceki yerel doğrulamada debug APK derlendi, seçili testlerde 26 test geçti ve bir canlı entegrasyon testi atlandı. Fiziksel telefon ve yayımlanmış Windows 1.0.1 ile yeni kurulum, kilit ekranında bildirim ve komutun gerçekten uygulanması bu planın başlangıç kabulüdür. [Android sürümü](https://github.com/Rel0adediso/kvieta-mobile/releases/tag/alpha-1.4) · [Windows sürümü](https://github.com/Rel0adediso/Kvieta-app/releases/tag/v1.0.1) · [Android test kaynakları](../app/src/test/java/com/kvieta/companion)

## Uygulama kimin hangi işini çözecek?

| Kişi | İlk kullanım | Tekrar gelme sebebi |
|---|---|---|
| Yalnız telefon kullanan kişi | “Telefonda başla” ile bir niyet yazar veya süre seçer. İlk odak oturumu çevrimdışı çalışır. | Kaydettiği ders veya iş rutinini başlatır, kendi hedefini ve haftasını görür. |
| Windows ve telefon kullanan kişi | “Bilgisayar bağla” ile mevcut QR akışını tamamlar. Daha önce eşleşmiş kullanıcı doğrudan cihazına ulaşır. | PC’nin durumuna bakar, mola verir, ardından desteklenen sürümlerde aynı odak oturumunu yanında götürür. |
| Ebeveyn | Yetkili PC’yi eşler. Bekleyen talep varsa cihaz adı, istenen süre, gerekçe ve bitiş zamanını görür. | Talebi yanıtlar ve verilen sürenin hangi cihazda uygulandığını kontrol eder. |
| Aile üyesi | İlk aile sürümünde talebini bugün olduğu gibi Windows’tan gönderir. Telefon veya tabletin aile cihazı olarak eklenmesi daha sonraki aşamadır. | Kendi planını, kalan zamanı ve geçici iznin bitişini anlayabilir. |

**Bugün** ekranında seçili cihaz veya kişi her zaman görünür. Etkin odak oturumu ya da bekleyen aile talebi ilk sırayı alır. Rutinler planlama ve odak başlatmayı, Geçmiş oturum ve kullanım raporlarını, Cihazlar eşleşme ve bağlantı durumunu taşır. PC’nin mevcut beş sekmesi cihaz ayrıntısından ulaşılabilir. Önce telefonda başlama ve mevcut PC yönetimi akışlarını küçük ekranda deneyip gezinmeyi kesinleştiririz.

## Hangi sırayla geliştirelim?

### 1. PC komutları ve bağlantı güvenilirliği

**Teslimat.** Android tarafında oturum komutunu kalıcı kimliğiyle takip et. Kullanıcı “İletildi”, “PC işliyor”, “Uygulandı”, “Başarısız” veya “Süresi doldu” durumunu görebilsin. Windows 1.0.1 son komutun sonucunu zaten yayımlıyor. Kimliği eşleşen sonuç ve güncel oturum durumu birlikte yeterli olduğunda “Kilitlendi” göster. Sonuç eksikse son gözlenen durum ve zamanı görünür kalsın. Uygulama yeniden açıldığında takibe devam et. Widget ve panel aynı güncellik hesabını kullansın.

**Eşlik eden işler.** İlk eşleştirme tamamlandığında bildirim kaydını eşitle. Bildirim ilgili talep ve cihaza gitsin. Talep o sırada sonuçlandıysa son durumunu aç. README indirme bağlantılarını, 1.3 geçişini ve web rehberini yayımlanan APK ile doğrula.

**Çıkış ölçütü.** Windows 1.0.1 ve fiziksel Android ile kilit, mola, devam ve ek süre senaryolarını kaydet. PC komutu almadan çevrimdışı olduğunda erken başarı görülmesin. Aynı ileti iki kez geldiğinde tek işlem oluşsun. Ağ değişimi ve uygulama yeniden açılışı sonrasında durum toparlansın. Bu aşama mevcut Windows protokolüyle başlayabilir. [Android komut akışı](../app/src/main/java/com/kvieta/companion/connection/ConnectionModel.kt) · [Windows komut işleme](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/src/Kvieta.App/Services/DashboardRelay.cs)

### 2. İlk bağımsız Android sürümü

**Teslimat.** Eşleşmesiz başlangıç, süre ve isteğe bağlı niyet, başlat/duraklat/devam/bitir, mola, kayıtlı rutin ve son oturumlar. Örneğin kullanıcı “Akşam dersi” adıyla 40 dakika çalışma ve 10 dakika mola kaydeder. Ertesi gün bu rutini Bugün ekranından tekrar başlatır. İlk açılışta yalnız seçtiği işlevin gerektirdiği izin istenir. Telefonda odak başlatmak için bağlantı, kamera veya kullanım erişimi gerekmez.

**Uygulama.** Oturum kimliği, süre, başlangıç ve duraklama bilgilerini cihazda sakla. Ekrandaki her saniyeyi veritabanına yazmak yerine süreyi saatten hesapla. Aynı açılış döngüsünde uyku süresini de sayan tekdüze saat kullan. Telefon yeniden başlatıldığında kalıcı zaman bilgisiyle oturumu uzlaştır. Widget ve uygulama aynı kayıt üzerinden çalışsın. Android 1.4’ten yükselten kullanıcı mevcut PC’sine erişebilsin.

**Çıkış ölçütü.** Uçak modunda ilk oturumu başlatıp bitir. Ekranı kapat, uygulama sürecini sonlandır, yeniden aç ve cihazı yeniden başlat. Kalan süre ve geçmişteki kayıt tutarlı olsun. Bildirim iznini reddeden kişi oturumu uygulama içinden tamamlayabilsin. [Android saatleri](https://developer.android.com/reference/android/os/SystemClock)

### 3. Telefon kullanımı ve dikkat dağıtan uygulamalar

**Teslimat.** İsteğe bağlı kullanım erişimiyle uygulama bazında günlük süre, haftalık eğilim ve hedef hatırlatması. İlk kaydırma molasını kullanıcı tarafından eklenen bir kısayolla sun. Örneğin o kısayoldan video uygulamasını açan kişi “5 dakika kullan” seçer. Uygulamanın özgün ikonuyla açılması bu ilk sürümde normal şekilde çalışır.

**Uygulama.** Günlük özetleri yerelde üret. Android’in ham olaylara erişim süresi sınırlı olduğu için eksik günleri “veri yok” olarak göster. Uygulama sürelerinin toplamı ile kişinin ekranda geçirdiği zamanı açıkça adlandır. Bölünmüş ekran, ekran kilidi ve gece yarısı örnekleri için beklenen sonucu önceden yaz. Özgün uygulama açılışına müdahale, yönetilen cihazlarda uygulama askıya alma ve telefonda Web Guard için ayrı prototipler değerlendir. Her biri farklı izin ve dağıtım koşullarına sahip. [Kullanım istatistikleri](https://developer.android.com/reference/android/app/usage/UsageStatsManager) · [Arka plan etkinlikleri](https://developer.android.com/guide/components/activities/secure-bal) · [Google Play erişilebilirlik politikası](https://support.google.com/googleplay/android-developer/answer/16558241)

**Çıkış ölçütü.** Ölçülmüş bir kullanım senaryosunda süre farkının nedenini açıklayabil, izin geri alındığında ölçümü durdur ve geçmişi silme işlemini doğrula. İlk pilotta hangi bilgiyi gören kullanıcının rutinini gerçekten değiştirdiğini incele. Otomatik müdahale ancak prototipte kapsama, pil tüketimi, kullanıcı kontrolü ve dağıtım yolu doğrulanınca sürüm kapsamına girer.

### 4. İki cihazda ortak odak oturumu

**İlk adım.** Windows 1.0.1’in gönderdiği kalan odak süresini son gözlem zamanıyla göster. İki yönlü devir için Windows ve Android’e birlikte özellik desteği bildirimi, ortak oturum kimliği, sürüm numarası, hedef, duraklama durumu ve oturumu yürüten cihaz bilgisi ekle. Mevcut kilit veya devam komutu ayrı bir PC oturum işlemi olarak kalır.

**Devir örneği.** PC’deki “Sunuma hazırlan” oturumunda 18 dakika var. Kullanıcı telefonda devam etmeyi seçer. PC devri başlatır, telefon hazır olduğunu bildirir. PC son süreyi kaydedip sahipliği yeni sürüm numarasıyla telefona devreder. Telefon bu kaydı aldıktan sonra sayacı sürdürür. Kabul gecikince ekranda “Devir bekleniyor” görünür. Devir kaydı yoldayken bağlantı koparsa PC oturumu kendi başına yeniden başlatmaz. Cihazlar geri bağlandığında aynı kaydı okuyarak tek sahipte buluşur. Bu ilk sürümde devir iki cihaza da erişilebildiği sırada başlar.

**Çıkış ölçütü.** PC → Android ve Android → PC sırasında ağı kes, kabulü yinele, bir cihazı yeniden başlat. Sonuçta tek oturum sahibi ve geçmişte tek tamamlanma kaydı olsun. Eski Windows veya eski APK ile eşleşmede desteklenen görüntüleme ve yönetim işlevleri kullanılabilsin. [Windows odak özeti](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/src/Kvieta.App/MainWindow.Dashboard.cs)

### 5. Aile talepleri ve birden fazla cihaz

**Teslimat sırası.** Önce tek PC için talep kutusu ve karar geçmişi. Ardından ikinci bilgisayarı mevcut eşleşmeyi koruyarak ekleme, kişi–cihaz ilişkisi ve çocuk tarafında kendi planını görme. Geçici izinler için dakika, hedef uygulama veya alan adı, bitiş saati ve karar sahibi belirli olsun. Birden fazla ebeveyn eklenirse aynı talebe çelişen cevapların sonucunu yetkili cihaz belirlesin.

**Bağımlılık.** Bugünkü relay bir odada son özeti, son kararı ve bir bildirim kaydını taşıyor. Telefonun kapalı olduğu aralıkta oluşan bütün talepleri göstermek için yetkili cihazda geçmiş ve cihazın son okuduğu yerden devam eden bir aktarım gerekli. Her kişi ve cihazın izinleri, son senkron zamanı, anahtarı ve iptali ayrı izlenmeli. Windows aile politikası değişikliklerini Guardian doğrular. Yönetici telefonu ile PIN kurtarma veya cihaz devri ayrıca yetkilendirilmiş bir akıştır. [Relay uygulaması](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/companion-relay/src/worker.mjs) · [Aile yetkilendirmesi](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/docs/mobile-parent-policy-v1.md) · [Yönetici cihazı](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/docs/MANAGER_DEVICE_PROTOCOL.md)

**Çıkış ölçütü.** Aynı adlı iki bilgisayarda doğru cihazı seç, bir cihazın erişimini kaldır, diğerini kullanmaya devam et. İki kez onay, eski bildirim, süresi dolmuş talep ve cihaz değişiminde yeni bir izin yalnız doğru kullanıcıya ve bir kez uygulanabilsin.

### 6. Ortak rapor ve süre bütçesi

**Önce rapor.** Kullanıcının seçtiği gün sınırı, uygulama kategorileri ve cihaz kaynağı tanımlansın. PC’de 20 dakika, telefonda 10 dakika kullanımın 5 dakikası çakışıyorsa cihaz satırları 20 ve 10, kişinin etkin olduğu toplam zaman 25 dakikadır. Odak sayacı ile ölçülen uygulama kullanımı ayrı ölçülerdir. Bir cihaz eksik veri gönderdiyse raporda kapsamı göster.

**Ardından bütçe.** Kullanıcı önce örneğin iki cihazda toplam 60 dakikalık eğlence hedefi seçsin ve gerçekleşeni görsün. Bağlayıcı bir aile limiti ayrıca cihazların uygulama yeteneğini ve çevrimdışı harcamayı çözmeyi gerektirir. Önerilen ilk modelde 60 dakikanın 40’ı PC’ye, 20’si telefona ayrılır. Cihaz bağlantısızken yalnız kendi payını kullanır, kalan pay bağlantı varken taşınır. Paylar cihazda harcanan dakikayı ölçer. Bunun kişinin çakışmaları çıkarılmış ekran süresinden farklı olduğu arayüzde açıklanır.

**Çıkış ölçütü.** Aynı gün iki cihazı çevrimdışı kullan, saat dilimini değiştir, gece yarısını geç ve aynı veriyi tekrar eşitle. Günlük toplamlar tekrar üretilebilir olsun. Cihaz bütçelerinin toplamı verilen hakkı aşmasın. Telefonun ilgili sınırı gerçekten uygulayabildiği cihaz türlerinde bağlayıcı limit sunulsun.

## Teknik uygulama ve veri kararları

- **Mevcut uygulama üzerinden ilerle.** Kotlin, Compose, paket kimliği, sürüm imzası, Keystore eşleşmesi ve çalışan PC istemcisi başlangıç noktası. İlk yeni ekran eklenirken bağlantı UI’ını eşleştirme, cihaz ayrıntısı ve PC yönetimi sorumluluklarına göre kademeli ayır. Bağımsız odak ve rutinler ayrı veri kaynağı kullanır. Eski eşleşmeyi ilk cihaz kaydına taşıyan geçiş tekrar çalıştırıldığında aynı sonuca ulaşmalı. [Mevcut uygulama](../app/src/main/java/com/kvieta/companion/ui/CompanionApp.kt) · [Cihaz kimliği](../app/src/main/java/com/kvieta/companion/connection/DeviceIdentity.kt) · [Android mimari rehberi](https://developer.android.com/topic/architecture/recommendations)
- **Yetkili kayıt sahibini tanımla.** Telefon odak ve kullanım kaydını, PC kendi oturum durumunu, Guardian korunan aile kurallarını yönetir. İlk protokol uzantıları isteğe bağlı alanlar olsun. Yeni işlem ancak karşı cihaz yeteneğini bildirirse sunulsun. Komut kimliği, hedef, sona erme zamanı ve sonucu cihaz yeniden başladığında da korunmalı.
- **Senkronizasyonu olaylarla yürüt.** Bildirim bir değişiklik olduğunu haber verir. Uygulama veya kalıcı arka plan işi güncel sonucu okur. Ekrandaki sayaç son zaman bilgilerinden hesaplanır. Relay’in güncel sürümünde aynı odaya art arda özet yazımları arasında 45 saniyelik sınır var. Yükleme, bekleme ve çevrimdışı durumları bunu hesaba katmalı. [Relay yazma davranışı](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/companion-relay/src/worker.mjs) · [Firebase mesaj teslimi](https://firebase.google.com/docs/cloud-messaging/android/receive-messages)
- **Kendi verisi ve paylaşım tercihi görünür olsun.** Kullanım erişimini yalnız rapor açıldığında iste. Varsayılan öneri, telefonun uygulama ayrıntılarını yerelde tutmak ve cihazlar arasında paylaşılacak özetleri kullanıcının seçmesi. Odak notları da kişisel veridir. Ayarlarda cihazı ayırma, geçmişi silme ve hangi bilgilerin eşlendiğini görme akışları olsun. İlk pilot için 30 günlük yerel ayrıntı ve daha uzun geçmiş için günlük toplamlar değerlendirilsin. Saklama süresi ve diğer cihazdaki kopyayı silmenin çevrimdışı davranışı aile pilotundan önce kesinleştirilmeli.
- **Gelişmiş Android özelliklerini ihtiyaçla eşleştir.** İlk bağımsız sürüm sonrasında Hızlı Ayarlar düğmesi ve rutin widget’ı düşük sürtünmeli eklemeler. Bildirim sessizleştirme kullanıcı izniyle Kvieta’nın odak kuralı üzerinden prototiplensin. Android Web Guard için yerel VPN değerlendirilirse kullanıcının mevcut VPN’iyle aynı profildeki çakışma test edilsin. Yüksek yetki isteyen tüm telefon korumasının hedef cihaz ve kurulum biçimi ayrı tanımlansın. [Android odak kuralları](https://developer.android.com/about/versions/15/behavior-changes-15) · [Android VPN](https://developer.android.com/develop/connectivity/vpn)

## İlk iki geliştirme döngüsü

Süre tahmini için ekip büyüklüğü ve cihaz erişimi henüz belirlenmedi. Aşağıdaki sıra, bir Android geliştiricisinin mevcut Windows sürümüyle başlayabileceği iş paketlerini gösterir. Windows ve relay değişiklikleri dördüncü aşamadan itibaren aynı sürüm planına alınır.

| Sıra | İlk iş | Tamamlanma kanıtı |
|---|---|---|
| 1 | Yayımlanan Alpha 1.4 + Windows 1.0.1 ile başlangıç durumunu kaydet. Yerel ağ, farklı ağ ve PC çevrimdışı senaryolarını çalıştır. | Gerçek cihaz, sürümler, beklenen/gözlenen sonuç ve sorun kaydı. |
| 2 | Oturum komutu durum takibini ve bekleyen komutu yeniden açılışta sürdürmeyi uygula. | Gecikmiş, yinelenen, yanlış kimlikli ve süresi dolan sonuçlarda doğru ekran durumu. |
| 3 | Bildirimleri doğru talebe bağla, ilk eşleştirmede kaydı yenile, widget’a son gözlem zamanını ekle. | Telefon kilitliyken ve bildirim izni kapalıyken iki ayrı uçtan uca sonuç. |
| 4 | 1.4’ten yükseltmeyi, imzayı ve indirme rehberini doğrula. | Yerinde güncellenen telefonda eşleşmiş PC’ye erişim. Bu noktada ilk düzeltme sürümü bağımsız çıkabilir. |
| 5 | Eşleşmesiz başlangıç, yerel odak oturumu ve kapanıp açılma sonrası geri yüklemeyi bir uçtan diğerine geliştir. | İlk kez yükleyen kişi ağ kapalıyken oturum bitirir. Eski kullanıcı PC yönetimine erişir. |
| 6 | Bir rutin kaydetme, tekrar başlatma ve son oturumları görmeyi ekle. | Pilot kullanıcı aynı rutini ikinci bir günde yardımsız başlatır. |

**Pilot ve yayın kararı.** Üç ayrı kullanıcı yolculuğuyla küçük pilot yap. Telefonda başlama, var olan PC’yi yönetme ve bir aile talebini sonuçlandırma. Görevi tamamlama, ilk başarılı işleme kadar geçen süre, yanlış başarı bildirimi ve sonraki gün tekrar kullanım bulgularını kullanıcı onayıyla kaydet. Android 8 tabanını, güncel bir Android sürümünü, en az iki üreticide fiziksel arka plan davranışını, küçük ekranı, büyük yazıyı ve TalkBack’i kapsa. Yeni APK/eski PC ile eski APK/yeni PC kombinasyonlarını protokol değişirken tekrar çalıştır. GitHub APK kanalında imzalı bir pilotla başlamak, mağaza dağıtım kararını izin gerektiren özelliklerin kapsamı netleştiğinde vermek önerilir.

**İlk bağımsız sürümü**, bir kişi telefonunda rutinini kaydedip iki ayrı günde çevrimdışı tamamlayabildiğinde ve mevcut kullanıcı aynı APK ile PC’sini güvenilir biçimde yönetebildiğinde yayınlamayı öneriyorum. Sonraki yatırım kararını pilot belirlesin. Kullanıcılar nerede vakit harcadığını anlamakta zorlanıyorsa kullanım raporlarına, işi PC’den telefona taşımakta zorlanıyorsa ortak odağa öncelik verilsin. Her iki yol için de teknik bağımlılıklar ve kabul ölçütleri yukarıdaki aşamalarda tanımlı.
