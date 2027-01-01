# Server notifikasi (Cloudflare Workers)

Mengirim push notification:

- status booking berubah: ke pelanggan
- booking baru: ke petugas
- promo baru: ke pelanggan
- pengingat servis berkala: ke pelanggan (terjadwal, lihat bagian "Pengingat servis")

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

## Asisten tanya jawab (endpoint /chat)

Worker yang sama melayani asisten di aplikasi pelanggan (ikon headset atau gelembung di Beranda).
Asisten memakai Gemini, hanya menjawab, dan tidak mengubah data apa pun.

1. Buat kunci API di https://aistudio.google.com/apikey (paket gratis, tanpa kartu kredit).
2. Di Worker: **Settings** > **Variables and Secrets** > **Add**.
   Type **Secret**, nama `GEMINI_API_KEY`, nilai = kunci itu. **Deploy**.
   Opsional: variabel `GEMINI_MODEL` untuk mengganti model (bawaan `gemini-2.5-flash`).
3. Tempel ulang isi `worker.js` yang baru di **Edit code**, lalu **Deploy**.

Kunci hanya ada di Worker, tidak di aplikasi dan tidak di repositori. Selama `GEMINI_API_KEY` belum diisi,
`/chat` membalas 503 dan aplikasi menampilkan pesan serta tombol ke WhatsApp CS.

Yang dikirim ke Gemini: daftar layanan dan harga, nama dan jam buka bengkel, saldo poin, serta lima booking
terakhir pelanggan itu (layanan, bengkel, jadwal, status, total). Nama, alamat, telepon, email, dan catatan
tidak dikirim. Data dibaca dengan token pelanggan, jadi aturan Firestore tetap berlaku.

Batas: 10 pesan terakhir per permintaan, 500 huruf per pesan, 20 pertanyaan per jam per pengguna
(penghitung kasar di memori Worker). Kuota harian sebenarnya diatur Google.

## Pengingat servis dan pengaturan notifikasi

Pelanggan mengatur tiga saklar di Akun > Pengaturan & Notifikasi (disimpan di `users/{uid}`:
`notifStatus`, `notifPromo`, `notifServis`; kosong dianggap aktif). Worker melewatkan push status booking
bila `notifStatus` false, dan pengingat servis bila `notifServis` false. Promo memakai topik FCM,
jadi saklarnya berhenti berlangganan dari topik di perangkat. Riwayat di halaman Notifikasi tetap ditulis.

Pengingat servis berjalan dari Cron Trigger:

1. Di Worker: **Settings** > **Trigger Events** > **Add** > **Cron Triggers**, isi `0 1 * * *`
   (sekali sehari, 08.00 WIB), lalu simpan.
2. Tempel ulang isi `worker.js` yang baru di **Edit code**, lalu **Deploy**.

Mobil yang sisa jarak menuju servis berikutnya (servis terakhir + interval - odometer) tinggal 500 km atau
kurang diingatkan satu kali per target servis; penandanya field `pengingatUntuk` di dokumen mobil.
Paling banyak 8 pengingat per hari (batas permintaan keluar paket gratis), sisanya dikirim hari berikutnya.
