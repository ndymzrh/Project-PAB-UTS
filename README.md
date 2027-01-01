# Annova AutoCare

Aplikasi Android (Kotlin, XML, viewBinding) untuk booking servis bengkel. Ada dua peran: pelanggan
(booking, kendaraan, voucher, poin) dan petugas/pemilik bengkel (kelola booking, servis, teknisi).

## Teknologi

- Firebase Auth dan Firestore (data booking, voucher, poin, bengkel, teknisi)
- Mapbox untuk peta bengkel
- Cloudflare Worker (`push-server/worker.js`) untuk notifikasi FCM. Kunci layanan disimpan sebagai secret Worker, bukan di aplikasi.
- Tema terang/gelap disimpan di SharedPreferences

## Menjalankan

1. Letakkan `google-services.json` di `app/` (tidak ikut git).
2. Isi token Mapbox pada berkas resource yang diabaikan git, sesuai yang dipakai `MapActivity`.
3. Build: `./gradlew :app:assembleDebug`. Uji unit: `./gradlew :app:testDebugUnitTest`.

## Alur booking

`MENUNGGU_KONFIRMASI` -> `DIKONFIRMASI` -> `SEDANG_DISERVIS` -> `SELESAI`, atau berakhir `DITOLAK` / `DIBATALKAN`.

- Pelanggan bisa membatalkan atau mengubah jadwal selama booking belum diservis. Pembatalan mengembalikan voucher dan poin yang dipakai.
- Setiap bengkel menerima maksimal 3 booking aktif per jam (`SlotRepository.KAPASITAS`, samakan dengan `firestore.rules`). Jam yang penuh tidak bisa dipilih.
- Petugas mengonfirmasi atau menolak di tab Kelola Booking. Servis dimulai dan diselesaikan dari tab Servis.

## Aturan Firestore

`firestore.rules` harus dipublikasikan manual lewat Firebase Console setiap berubah. Aturan membatasi kolom yang boleh diubah petugas dan pelanggan pada booking.

## Batasan yang diketahui

- Poin saat servis selesai dihitung di aplikasi petugas, belum di server.
- Daftar belum berpaginasi dan belum ada pesan khusus saat offline.
- Teks antarmuka masih banyak di layout, belum di `strings.xml`.
- Build rilis belum memakai minify.
