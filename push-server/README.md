# Server notifikasi (Cloudflare Workers)

Mengirim push notification:

- status booking berubah: ke pelanggan
- booking baru: ke petugas
- promo baru: ke pelanggan

Selain push, worker menulis notifikasi dalam aplikasi (halaman Notifikasi) untuk pelanggan,
petugas, dan pemilik, jadi riwayatnya ada walau aplikasi penerima tertutup.
Akun layanan perlu izin Firestore (akun Firebase Admin SDK sudah punya).

Tidak memakai Cloud Functions, jadi proyek Firebase tetap di paket Spark.

## Pemasangan

1. Buat akun di https://dash.cloudflare.com/sign-up (paket Free).
2. **Workers & Pages** > **Create** > Worker "Hello World", beri nama `annova-notifikasi`, lalu **Deploy**.
3. **Edit code**: hapus isinya, tempel seluruh isi `worker.js`, lalu **Deploy**.
4. Firebase Console > **Project settings** > **Service accounts** > **Generate new private key**.
   Sebuah file JSON akan terunduh.
5. Di Worker: **Settings** > **Variables and Secrets** > **Add**.
   Type **Secret**, nama `FCM_SERVICE_ACCOUNT`, nilai = seluruh isi file JSON. **Deploy**.
6. Salin URL Worker (`https://annova-notifikasi.<akun>.workers.dev`) ke
   `SERVER_URL` di `app/src/main/java/id/ac/stmi/mobileproject/PushHelper.kt`, lalu build ulang.

**File JSON dari langkah 4 adalah kunci rahasia.** Jangan taruh di folder proyek, jangan di-commit,
jangan dikirim lewat chat. Kalau bocor, hapus kuncinya di Google Cloud Console.

## Uji coba

1. HP pelanggan: login, izinkan notifikasi, lalu keluar ke layar utama HP.
2. Perangkat lain (atau emulator): login petugas, ubah status booking pelanggan tersebut.
3. Notifikasi muncul di HP pelanggan.

Pada satu HP saja tidak bisa diuji: saat pelanggan logout, perangkatnya sengaja berhenti
menerima notifikasi akun itu.

Di Xiaomi, aktifkan **Autostart** untuk aplikasi ini, dan jangan "Force stop".
