# Kvieta Android teknik uygulama planı

2 Aralık 2026 · Başlangıç sürümleri Android Alpha 1.4 ve Windows 1.0.1

İlk uygulama sırası **PC komut takibi → telefonda odak ve rutin → kullanım raporları → cihazlar arası olay aktarımı → ortak odak ve aile yönetimi → ortak süre bütçesi**. İlk iki teslimat Android deposunda başlayabilir. Protokolü genişleten işlerde Android, Windows ve relay aynı örnek verilerle birlikte doğrulanır. Ürün kapsamı ve ekran hedefleri yol haritasında yer alıyor. [Ürün yol haritası](ANDROID-YOL-HARITASI.tr.md)

## Kullanacağımız yapı

| Parça | Başlangıç noktası | Eklenecek sorumluluk |
|---|---|---|
| Android arayüz | `CompanionApp`, `ConnectionScreen`, RemoteViews widget | Mevcut PC ekranını Cihazlar içinde aç. Telefonun Bugün, Rutinler ve Geçmiş akışına kendi ekran durumunu ver. Widget ve bildirim aynı ekran hedeflerini kullansın. |
| Android bağlantı | `ConnectionModel`, `DesktopClient`, `RelayClient`, `DeviceIdentity` | PC durumunu ve işlemleri bağlantı katmanında tut. Çoklu cihaz aşamasında özet, sıra, kuyruk ve token kaydını cihaz anahtarına bağla. |
| Android veri | `DeviceIdentity`, şifreli son özet ve bekleyen işlem | İlk aşamada mevcut şifreli depoyu genişlet. Bağımsız odakla birlikte oturum, rutin ve geçmiş için Room kullanmayı öneriyorum. Sonraki aşamalarda ölçüm özetleri ve cihaz metadatası aynı yerel veri katmanına eklenebilir. |
| Windows | `MainWindow.Dashboard`, `MobileCommandJournal`, `MobileTimeRequestStore`, `UsageLedger` | Mevcut komut sonucu ve oturum bilgisini kullan. Gerektikçe sürümlü oturum devri, aile olay geçmişi ve bütçe kaydı ekle. |
| Relay | `companion-relay/src/worker.mjs` ve v1 oda modeli | İlk paketlerde mevcut işleyişi kullan. Protokol genişlemesinde şifreli olayları sınırlı süreyle teslim et. Sonucu Windows/Guardian veya işlemin sahibi cihaz üretir. |

Android paket kimliği, yayın imzası ve Keystore kullanımı yükseltmenin temelidir. Room şema geçişlerinde veri korunur. Rutin düzenlemesi etkin veya geçmiş oturumun sürelerini değiştirmesin diye oturum başında rutin ayarlarının bir kopyası alınır. Relay anahtarları ve sertifika bağları mevcut korumalı depoda kalır. [Android başlangıcı](../app/src/main/java/com/kvieta/companion/ui/CompanionApp.kt) · [Bağlantı](../app/src/main/java/com/kvieta/companion/connection/ConnectionModel.kt) · [Cihaz kimliği](../app/src/main/java/com/kvieta/companion/connection/DeviceIdentity.kt) · [Room geçişleri](https://developer.android.com/training/data-storage/room/migrating-db-versions)

## 1. PC komutları, bildirimler ve widget

1. **Komutu kaydet, sonra gönder.** `PendingDecision` ve mevcut şifreli depoda işlem kimliği, oda, sıra, eylem, hazırlanma/gönderme zamanı ve son sonuç tutulur. Uygulama istek iletildikten sonra kapanırsa açılışta aynı işlemi izlemeye devam eder. Ağ yanıtı kaybolduğunda mevcut protokol izin verdiği sürece aynı şifreli paket ve işlem kimliği kullanılır. Sıra çakışması dönerse önce mevcut PC sonucunu ara ve işlemi belirsiz durumda izle. Yeni bir kullanıcı denemesi ile otomatik tekrar ayrı davranışlardır.
2. **Eski oda modeline göre sırala.** v1 relay son komutu tutuyor. Plan, kural ve ek süre işlemleri dahil aynı odaya yazan akışlar ortak bir gönderim kuralı kullanır. Önceki işlem sonuçlanana veya süresi dolana kadar ikinci işlemin üzerine yazılması engellenir. Kullanıcı bekleyen işlemi görür. Eşleşme değiştiğinde eski bekleyen kayıt yeni cihaza gönderilmez.
3. **PC’nin sonucunu eşleştir.** `DesktopClient` özetinden gelen `remoteCommand` kaydını oda, işlem kimliği ve mevcutsa sıra ile doğrula. Uygulama durumu hazırlanıyor, iletildi, PC işliyor, uygulandı veya süresi doldu olarak ilerler. v1 Windows başarısız denemeyi geçerlilik süresince yeniden işleyebildiği için `Failed` ilk görüldüğünde “PC yeniden deniyor” gösterilebilir. `Applied` komut kaydını doğrular. “PC kilitli” gibi cihaz durumu ise son güncel oturum özetinden gelir. Sonuç eksikse “Sonuç bekleniyor” ve son gözlem zamanı gösterilir. Yerel süre bittiğinde tekrar gönderim durur. PC’den kesin sonuç alınamadıysa kullanıcı “Sonuç doğrulanamadı” görür.
4. **Talebe doğrudan git.** `MainActivity`, `RequestPolling` ve Firebase servisi aynı talep yönlendirmesini kullanır. Bildirim hedefi cihaz ve talep kimliğini içerir. Açılışta geçerli eşleşme yeniden kontrol edilir. v1’de ilgili talep PC’nin güncel kaydında veya telefonda varsa detay açılır. Eski talep bulunamazsa açıklama ve güncel talep ekranı gösterilir. Kalıcı geçmiş 5. pakette gelir. Token, eşleşme tamamlanınca ve yenilenince WorkManager işiyle eşitlenir. Wi-Fi/mobil ağ değişimi ve bildirim tekrarı aynı kartı çoğaltmaz.
5. **Özet güncelliğini paylaş.** Widget ve ekran aynı `isStale` hesabını kullanır ve son gözlem zamanını gösterir. Yenileme başarısızsa eldeki özet kalır. Eşleşme kaldırıldığında cache ve bildirimin eski cihazı göstermesi önlenir.
6. **Yükseltmeyi doğrula.** Alpha 1.4 yüklü telefonda aynı paket ve imzayla yükseltme, eşleşmiş PC’ye geri dönüş ve güncelleme bağlantıları test edilir. Android README, Windows rehberi ve web indirme akışında 1.4 ve önceki imza geçişi bilgisi kaynağıyla karşılaştırılır.

**Test.** Bekleyen işlemin üzerine yazma, yanlış işlem kimliği, aynı paketin tekrarı, yeniden açılış, gerçek PC kapalıyken komut ve kilit ekranından talebi açma. `Applying → Failed → Applied` ve talep verilmişken cihaz çevrimdışı örneği özellikle doğrulanır. [Bekleyen karar modeli](../app/src/main/java/com/kvieta/companion/connection/PendingDecision.kt) · [Windows işlem kaydı](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/src/Kvieta.App/Services/MobileCommandJournal.cs) · [WorkManager](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)

## 2. Bağımsız odak, rutinler ve geçmiş

1. **Giriş akışını aç.** Eşleşmesi olan kullanıcı Bugün veya PC ayrıntısına ulaşır. Yeni kullanıcı ilk ekrandan “Telefonda başla” ya da “Bilgisayar bağla” seçer. Telefon tarafına girişte kamera, kullanım erişimi ve ağ gerekmiyor. Türkçe ve İngilizce kaynakları sistem dili veya kullanıcı seçimiyle yükle. Dil değişince çalışan oturumu ekrandan bağımsız tut.
2. **Oturum kaydını kur.** Room’da rutin, oturum ve çalışma/mola evresi kaydı. Oturum UUID’si, rutin kopyası, hedef süre, isteğe bağlı not, evre, durum ve zaman bilgisi içerir. `başlat → çalışıyor ↔ duraklatıldı → tamamlandı/erken bitti` geçişlerini tek veri işlemiyle doğrula. Mola ayrı evredir. Bildirim veya widget’tan gelen yinelenen işlem aynı evreyi ikinci kez bitirmez. Aynı telefonda tek etkin odak oturumu.
3. **Sayaç hesapla.** Aynı cihaz açılışında geçen süre için `elapsedRealtime` kullan. Başlatma ve duraklatmada UTC karşılığını da sakla. Yeniden başlatınca kalıcı zaman bilgisiyle kalan süreyi hesapla. Saat geri alınmışsa süreyi güvenli aralıkta tut ve gerekirse kullanıcıdan devam etmesini iste. Ekrandaki saniyeler kayıttan hesaplanır. Uygulama kapalıyken bildirim gecikebilse de açılışta sayaç doğru durumu gösterir.
4. **Rutinleri ve yerel geçmişi bağla.** Süre, mola, ad ve isteğe bağlı günler. Bugün’de sıradaki rutin görünür ve kullanıcı başlatır. Geçmiş tamamlanan ve erken biten oturumları gösterir. Gün bazında odak/mola toplamı, rutin düzenleme ve geçmişi silme işlemleri eklenir. İşlevler öncelikle Türkçe/İngilizce, büyük yazı ve TalkBack ile doğrulanır.

**Test.** Ağ kapalı ilk kurulum, çalışma/mola geçişi, çift dokunma, süreç ölümü, telefon yeniden başlatma, saat değişikliği, bildirim izni reddi ve 1.4’ten yükseltme. Kayıtlı rutin ikinci gün aynı ayarlarla başlatılabilmeli. [Android zaman kaynakları](https://developer.android.com/reference/android/os/SystemClock) · [Android alarm ve zamanlama](https://developer.android.com/develop/background-work/services/alarms)

## 3. Kullanım raporları, hatırlatma ve kaydırma molası

1. Rapor ilk açıldığında “Kullanım erişimi” ayarına yönlendir. Geri dönüldüğünde izni tekrar denetle. İzin iptal edilirse toplam üretimi durur ve geçmiş kayıtların silinmesi ayarlardan yapılabilir. Telefon odak özelliği erişim olmadan da çalışır.
2. `UsageStatsManager` üzerinden sınırlı aralıklarla olayları oku. Uygulama başına görünür kullanım aralıklarını topla, toplam ekran süresi hesaplanırken örtüşen aralıkları birleştir. Bölünmüş ekranı ve kilidi hesaba kat. Gece yarısında aralıkları böl. İşlenen son zamanı ve veri kapsamını sakla. Aynı aralığı yeniden okumak toplamı değiştirmesin. Toplanmamış günü “veri yok” olarak göster. Yeterli tarih oluşunca 7 ve 30 günlük eğilim, hedef ve hatırlatma ekle.
3. Android’in sabitlenebilir kısayoluyla kullanıcı seçtiği uygulama için Kvieta girişini ana ekrana ekler. Kvieta kısa bir niyet ekranı ve isteğe bağlı 5/10 dakika sunup hedef uygulamayı açar. Süre bitimi hatırlatmadır. Hedef kaldırılmışsa kısayol ayarına dönülür. Kullanım izni varsa başlangıç ve gerçekleşen kullanım rapora bağlanabilir.
4. Kendi ikonundan açılan uygulamaya müdahale için ayrı teknik deneme yap. Kullanıcı onayı ve dağıtım koşulları doğrulanan bir prototipte açılış kapsaması, pil kullanımı ve kolay kapatma test edilir. Yönetilen aile cihazında uygulama askıya alma, cihaz yönetimi yetkisiyle ayrıca denenir. İlk rapor ve kısayol sürümü bu iki denemeden bağımsız teslim edilebilir.

**Test.** Kontrollü kullanım kaydı, eşzamanlı iki uygulama, ekran kilidi, gün sınırı ve saat dilimi, veri olmayan gün, izin iptali ve hedef uygulamanın kaldırılması. [Kullanım istatistikleri](https://developer.android.com/reference/android/app/usage/UsageStatsManager) · [Android kısayolları](https://developer.android.com/develop/ui/compose/system/shortcuts/creating-shortcuts) · [Google Play erişilebilirlik politikası](https://support.google.com/googleplay/android-developer/answer/16558241) · [Cihaz yönetimi yetkileri](https://developer.android.com/reference/android/app/admin/DevicePolicyManager)

## 4. Cihazlar arası aktarım ve odak devri

1. **Önce salt görüntüleme.** Windows 1.0.1’in odak süresini `observedAtUtc` ile göster. Eski veride kalan değerin alındığı an görünür. PC ve telefon arasındaki odak devri ayrı eylemdir ve iki cihazın da desteklediği doğrulandıktan sonra açılır.
2. **Sözleşmeyi yaz.** Android ve Windows aynı örnek olay dosyalarını okur. Önerilen alanlar protokol sürümü, olay kimliği, gönderen, hedef, cihaz kapsamı, kayıt kimliği ve revizyonu, gönderim/son geçerlilik zamanı ve şifreli içerik. Yetki özelliğe göre kontrol edilir. Eski istemciler mevcut v1 endpoint’lerini kullanır. Yeni istemciler özellik desteğine göre yeni yolu seçer.
3. **Teslimi kalıcı yap.** Gönderen işlemi yerelde kaydeder. Relay olay boyutu, oda kotası ve saklama süresi sınırlarıyla şifreli olayı teslim eder. Alan cihaz son işlediği konumu ve olay kimliğini kalıcı saklar. Uygulama teslim onayları ile arka plan bildirimi farklı işlevlerdir. Geçmiş konum saklama süresini aştıysa yetkili cihazdan güncel kayıt ve yeni başlangıç konumu alınır. v1 odaları yeni akış doğrulanırken çalışmaya devam eder.
4. **Tek sahipli devir.** Hedef cihaz hazır olduğunu bildirir. Kaynak geçen süreyi son kez hesaplar, oturumu yerel işlem içinde durdurur ve aynı işlemde yeni sahip ile revizyonu aktarım kuyruğuna yazar. Hedef yalnız bu geçerli kayıt ulaştığında oturumu sürdürür. Sonucun gecikmesi kaynakta beklemede görünür. Devir kaydı yazıldıktan sonra kaynak bağlantı koptu diye sayacı kendi başına tekrar başlatmaz. Dönüşte cihazlar aynı oturum ve revizyonu okuyarak uzlaşır. İptal, kaynak sahiplik devrini kalıcı olarak kaydedene kadar mümkündür. Geçmiş oturum kimliğine göre tekilleşir.
5. **Ortak rutin ve gün sonu.** Oturum devri doğrulandıktan sonra ortak rutin tanımı paylaşılır. Süre ve günler ortak, uygulama kuralları cihaz bazındadır. Son ortak özet cihaz kullanımını, odak/mola sürelerini ve kullanıcının seçtiği devam notunu gösterir. Notu sadece kullanıcının paylaşmayı seçtiği cihazlar alır.

**Test.** v1 APK/yeni Windows, yeni APK/Windows 1.0.1, iki yönde devir, yarım kalmış aktarımdan sonra yeniden başlatma, ters sıralı olay, aynı teslimin tekrarı ve saklama süresi sonrası yeniden eşitleme. [Windows odak özeti](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/src/Kvieta.App/MainWindow.Dashboard.cs) · [Mevcut relay](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/companion-relay/src/worker.mjs)

## 5. Aile talep kutusu, roller ve çoklu cihaz

1. **Tek PC ile talep geçmişi.** Windows’ta `MobileTimeRequestStore` içindeki geçerli talep işleyişini koru. Önceki talepler için oluşturulma zamanı, cihaz, talep türü, süre, son durum ve uygulanma zamanını ayrı geçmiş kaydına yaz. Android görünümünde “Bekleyen” ve “Geçmiş” akışı. Bildirim doğrudan talep kimliğini açar ve sonuç değişmişse son durumu görür. Geçmiş ilk açılışta sayfalı gelir.
2. **İkinci PC’yi ekle.** Cihazın görüntülenen adı ile kalıcı kimliğini ayrı tut. Mevcut tek eşleşme ilk kayıt olarak taşınır. Özet, sıra numarası, bildirim kaydı ve bekleyen işlemler cihaz bazında okunur. Bir cihazın erişimi kaldırıldığında o cihaza ait bekleyen gönderiler, widget seçimi ve bildirim temizlenir. Diğer cihazın kaydı erişilebilir kalır.
3. **Kişi ve rol kapsamı.** Cihaz üyeliği kişiye, karar yetkisi role bağlıdır. Ebeveyn PC’deki bir çocuğun talebini yanıtlayabilir. Çocuk kendi planı, kalan süre ve kendi talep durumunu görür. Windows aile kurallarını Guardian doğrular. Birden fazla yönetici aynı talebe yanıt verirse yetkili işlem kaydı geçerli ilk kararı uygular. Diğer telefon son kararı alır. PIN kurtarma yetkisi mevcut ayrı yönetici kaydından gelir.
4. **Geçici izin.** Süre, belirli uygulama veya alan adı ve plan değişikliği ayrı talep türleri. Yetkili cihaz her tür için hedef, bitiş ve önceki politika değerini tutar. İstisna bitince geçerli ana politika tekrar uygulanır. İstisna açıkken ana kural düzenlenirse bitiş yeni kuralı silmez. Telefon veya tabletin yönetilen aile cihazı olarak katılması, hangi Android cihaz türünde kuralın gerçekten uygulanabildiği doğrulandıktan sonra açılır.

**Test.** İki aynı adlı cihaz, tek cihazı iptal, iki ebeveynden eşzamanlı yanıt, süresi dolmuş bildirim, cihaz değiştirirken bekleyen istek, ebeveyn erişimi kaldırıldıktan sonra eski onay ve geçici izin biterken yeni ana kural. [Aile politikası yetkisi](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/docs/mobile-parent-policy-v1.md) · [Yönetici cihazı protokolü](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/docs/MANAGER_DEVICE_PROTOCOL.md)

## 6. Ortak rapor ve süre bütçesi

1. **Ölçüm tanımı.** Rapor günü kişinin seçtiği saat diliminde. Uygulama kullanımı, ölçülen ekran süresi ve odak oturumu ayrı alanlar. Cihaz dışına paylaşılması seçilmiş kullanım aralıkları aynı gün için birleştirilir. Kaynak kapsamı ve son eşitleme görünür. Eşzamanlı 5 dakika varsa PC’de 20 ve telefonda 10 dakika, birleşik ekranda 25 dakikadır. Uygulama listesi ve günlük toplamın cihazlar arası paylaşımı ayrı tercihler olabilir.
2. **Önce ortak hedef.** Cihazların ölçtüğü eğlence süresini kullanıcıya göster. İsteğe bağlı günlük 60 dakikalık hedef ve uyarı. Anında veya kesin kısıtlama vaadi gerektirmez. Hangi uygulamanın hangi kategoriye girdiğini kullanıcı düzenleyebilir.
3. **Ardından bağlayıcı limit.** Kuralı uygulayabilen cihazlara gün başında 40 + 20 dakika gibi paylar ver. Pay kaydı gün, cihaz, kategori ve sürümle tutulur. Cihaz çevrimdışı yalnız tahsisli miktarı harcar. Pay taşınmadan önce gönderen cihazdaki aktarılacak bakiye kullanım dışı işaretlenir, yetkili kayıt bunu onaylar ve sonra alıcıya yeni pay yazılır. Bağlantı işlem ortasında koparsa pay geçici olarak bekler. Tekrarlanan aktarım iki ayrı hak oluşturmaz.
4. **Raporu denetlenebilir yap.** Gün sınırı, yaz saati, yeni eşleşen cihaz ve silinen geçmişte uygulanan kural açık. Bağlayıcı bütçe cihazların harcadığı süre üzerinden, birleşik kişi raporu ise çakışmayı çıkaran zaman üzerinden hesaplanır.

**Test.** İki cihaz çevrimdışı, aynı anda harcama, pay iadesi onayı kayıp, gün devri, yaz saati ve saat dilimi değişimi, tekrar eşitleme. Toplam tahsis verilen hakkı aşamaz.

## İsteğe bağlı Android yüzeyleri

| Özellik | Uygulama sırası ve yöntemi |
|---|---|
| Hızlı Ayarlar ve widget | 2’den sonra. Kaydedilmiş rutini aç, etkin oturumu göster, duraklatma veya devamı oturumun aynı işlem yoluna bağla. |
| Bildirim sessizleştirme | 2’den sonra. Açık kullanıcı tercihiyle Kvieta’nın kendi odak kuralını yönet. Oturum bitince yalnız Kvieta kuralını sona erdir. [Android DND davranışı](https://developer.android.com/about/versions/15/behavior-changes-15) |
| NFC ve Wear OS | 2’den sonra. Önce NFC etiketiyle seçili rutini uygulamada açan küçük pilot. Saat sürümünde sayaç, başlat ve mola aynı telefon oturumunu kullansın. Ortak PC oturumu 4’e bağlı. |
| Android Web Guard | 3’ten sonra ayrı prototip. Yerel VPN ile alan adı kapsamını, kullanıcı iznini ve mevcut VPN ile çakışmayı doğrula. PC’deki kısa video ve SafeSearch davranışlarını özellik bazında ayrıca değerlendir. [Android VPN](https://developer.android.com/develop/connectivity/vpn) |

## Uygulama paketleri ve sürüm ölçütleri

| Paket | İlk doğrulama | Yayın adayı için beklenen sonuç |
|---|---|---|
| **A · Mevcut eşlikçi** | Windows 1.0.1 fiziksel cihaz kaydı, sonra komut modeli, sonra FCM ve widget | 1.4 yükseltmesi eşleşmeyi korur. Yerel ve uzak ağda işlem sonucu doğru. |
| **B · Telefon temeli** | İlk ekran, Room ve sayaç, ardından rutin ve geçmiş | Eşleşmesiz uçak modu ve yeniden başlatma geçer. PC akışı erişilebilir. |
| **C · Telefon raporları** | Kullanım erişimi ve yerel hesap, ardından hatırlatma ve kısayol | Ölçülen senaryo, izin iptali ve gün sınırı geçer. |
| **D · Protokol ve uygulamaları** | Sözleşme örnekleri → Android/.NET birlikte çalışma → deneme relay’i | Yeni protokol desteklenen cihazlarda açılır. 4 ve 5 ayrı pilotlarla yayımlanabilir. |
| **E · Ortak bütçe** | Önce rapor ve hedef, sonra uygulamayı destekleyen cihazlarda pay defteri | Veri kapsamı görünür. İki çevrimdışı cihaz verilen toplamı aşamaz. |

Android CI’da `testDebugUnitTest`, `lintDebug` ve `assembleDebug` çalıştırılır. Room geçişi gerçek eski veri örneğiyle denenir. Windows’ta `Kvieta.Core.SmokeTests`, mevcut TLS/relay fixture’ları ve Guardian politika senaryoları kullanılır. Relay davranışı `companion-relay` içinde `npm test` ile sınanır. Fiziksel cihaz matrisi Android 8 uyumluluğunu, güncel Android’de izinleri ve en az iki üreticide arka plan davranışını kapsar. Her yayında kalıcı üretim sertifikası doğrulanır. Test APK’sı ayrı paket kimliğiyle tutulur. Yükseltme pilotu için üretim paket kimliği ve mevcut imza gerekir. [Android CI](../.github/workflows/build-release.yml) · [Windows ve Android birlikte çalışma testi](https://github.com/Rel0adediso/Kvieta-app/blob/v1.0.1/docs/dashboard-protocol-v1.md#doğrulama-ve-sınırlar)

**İlk kod değişikliğini** `PendingDecision`, `ConnectionModel` ve `DesktopClient` üzerinden yapardım. Önce kayıp yanıt sonrasında yanlış “uygulandı” durumunu yakalayan bir test, ardından işlem kimliğine bağlı durum takibi. Bu parça Android’de bittiğinde eşleşmesiz odak akışı için ilk yerel oturum kaydı açılır. Telefon açılış deneyimi A paketinin fiziksel testi sürerken ayrı iş olarak geliştirilebilir.
