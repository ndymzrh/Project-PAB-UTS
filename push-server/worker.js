/**
 * Server pengirim notifikasi Annova AutoCare (Cloudflare Workers).
 *
 * POST  Authorization: Bearer <Firebase ID token>, dengan salah satu body:
 *   {"bookingId":"BK-..."}              staf mengubah status  -> perangkat pelanggan
 *   {"bookingId":"BK-...","baru":true}  pelanggan baru booking -> topik "staf"
 *   {"promoId":"KODE"}                  staf menambah promo    -> topik "promo"
 *
 * Data dibaca dari Firestore memakai token pemanggil, jadi aturan keamanan Firestore tetap
 * berlaku dan token palsu ditolak. Teks notifikasi disusun di sini, bukan dikirim aplikasi.
 *
 * Secret yang wajib diisi di Cloudflare: FCM_SERVICE_ACCOUNT (isi file JSON service account).
 */

const BATAS_UMUR_MS = 5 * 60 * 1000;

export default {
  async fetch(request, env) {
    if (request.method !== 'POST') return balas(405, 'Gunakan POST');
    try {
      return await kirimNotifikasi(request, env);
    } catch (e) {
      console.error(e);
      return balas(500, 'Gagal mengirim notifikasi');
    }
  },
};

async function kirimNotifikasi(request, env) {
  const akun = JSON.parse(env.FCM_SERVICE_ACCOUNT);
  const idToken = (request.headers.get('Authorization') || '').replace(/^Bearer /, '');
  const uid = uidDari(idToken);
  if (!uid) return balas(401, 'Belum login');

  const body = (await request.json().catch(() => null)) || {};
  const dasar = `https://firestore.googleapis.com/v1/projects/${akun.project_id}/databases/(default)/documents`;
  const baca = (path) =>
    fetch(`${dasar}/${path}`, { headers: { Authorization: `Bearer ${idToken}` } });
  const konteks = { akun, uid, baca };

  if (idSah(body.promoId)) return promoBaru(konteks, body.promoId);
  if (!idSah(body.bookingId)) return balas(400, 'Permintaan tidak valid');
  return body.baru === true
    ? bookingBaru(konteks, body.bookingId)
    : statusBooking(konteks, body.bookingId);
}

async function staf({ uid, baca }) {
  const res = await baca(`users/${encodeURIComponent(uid)}`);
  if (!res.ok) return false;
  const role = teks(await res.json(), 'role');
  return role === 'petugas' || role === 'pemilik';
}

/** Perubahan status oleh staf, dikirim ke perangkat pelanggan pemilik booking. */
async function statusBooking(konteks, bookingId) {
  if (!(await staf(konteks))) return balas(403, 'Hanya staf');
  const { akun, baca } = konteks;

  const res = await baca(`bookings/${bookingId}`);
  if (!res.ok) return balas(404, 'Booking tidak ditemukan');
  const booking = await res.json();
  if (!baruSaja(booking.fields?.updatedAt?.timestampValue)) {
    return balas(409, 'Status tidak baru saja berubah');
  }

  const pesan = isiPesan(booking, bookingId);
  const customerId = teks(booking, 'customerId');
  if (!pesan || !customerId) return balas(200, 'Tidak ada yang perlu dikirim');

  const resToken = await baca(`users/${encodeURIComponent(customerId)}/fcmTokens`);
  if (!resToken.ok) return balas(502, 'Gagal membaca token pelanggan');
  const daftar = ((await resToken.json()).documents || []).map((d) => d.name.split('/').pop());
  if (daftar.length === 0) return balas(200, 'Pelanggan belum punya perangkat terdaftar');

  // Paket gratis Cloudflare membatasi jumlah permintaan keluar, jadi perangkat dibatasi.
  const terkirim = await kirimFcm(
    akun, daftar.slice(0, 10).map((token) => ({ token })), pesan, bookingId, { bookingId },
  );
  return balas(200, `Terkirim ke ${terkirim} perangkat`);
}

/** Pelanggan baru saja membuat booking, dikirim ke semua petugas. */
async function bookingBaru({ akun, uid, baca }, bookingId) {
  const res = await baca(`bookings/${bookingId}`);
  if (!res.ok) return balas(404, 'Booking tidak ditemukan');
  const booking = await res.json();
  if (teks(booking, 'customerId') !== uid) return balas(403, 'Bukan booking Anda');
  if (teks(booking, 'status') !== 'MENUNGGU_KONFIRMASI' || !baruSaja(booking.createTime)) {
    return balas(409, 'Bukan booking baru');
  }

  // Topik bisa diikuti siapa saja yang memakai aplikasi, jadi nama dan plat tidak dicantumkan.
  const pesan = {
    judul: 'Booking baru masuk',
    isi: `Jadwal ${teks(booking, 'bookingDate')}, ${teks(booking, 'bookingTime')} di ${teks(booking, 'workshopName')}. Menunggu konfirmasi.`,
  };
  // Pemilik mengikuti 'staf_semua'; petugas hanya mengikuti topik bengkelnya.
  const tujuan = [{ topic: 'staf_semua' }];
  const idBengkel = teks(booking, 'workshopId');
  if (idBengkel) tujuan.push({ topic: topikBengkel(idBengkel) });
  const terkirim = await kirimFcm(akun, tujuan, pesan, bookingId, {
    bookingId, tujuan: 'booking_staf',
  });
  return terkirim ? balas(200, 'Terkirim ke petugas') : balas(502, 'Gagal mengirim');
}

/** Promo yang baru ditambahkan staf, dikirim ke semua pelanggan. */
async function promoBaru(konteks, promoId) {
  if (!(await staf(konteks))) return balas(403, 'Hanya staf');

  const res = await konteks.baca(`promos/${encodeURIComponent(promoId)}`);
  if (!res.ok) return balas(404, 'Promo tidak ditemukan');
  const promo = await res.json();
  if (!baruSaja(promo.createTime)) return balas(409, 'Bukan promo baru');

  const berakhir = Number(promo.fields?.berakhir?.integerValue || 0);
  const sampai = berakhir
    ? ` Berlaku sampai ${new Date(berakhir).toLocaleDateString('id-ID', {
        day: 'numeric', month: 'long', year: 'numeric', timeZone: 'Asia/Jakarta',
      })}.`
    : '';
  const pesan = {
    judul: `Promo baru: ${teks(promo, 'judul')}`,
    isi: `Pakai kode ${teks(promo, 'kode')}.${sampai}`,
  };
  const terkirim = await kirimFcm(konteks.akun, [{ topic: 'promo' }], pesan, `promo-${promoId}`, {
    tujuan: 'promo',
  });
  return terkirim ? balas(200, 'Terkirim ke pelanggan') : balas(502, 'Gagal mengirim');
}

async function kirimFcm(akun, tujuan, pesan, tag, data) {
  const aksesGoogle = await tokenGoogle(akun);
  let terkirim = 0;
  for (const sasaran of tujuan) {
    const res = await fetch(
      `https://fcm.googleapis.com/v1/projects/${akun.project_id}/messages:send`,
      {
        method: 'POST',
        headers: { Authorization: `Bearer ${aksesGoogle}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({
          message: {
            ...sasaran,
            notification: { title: pesan.judul, body: pesan.isi },
            data,
            android: { priority: 'HIGH', notification: { tag } },
          },
        }),
      },
    );
    if (res.ok) terkirim++;
    else console.warn('FCM', res.status, await res.text());
  }
  return terkirim;
}

/** Harus sama dengan namaTopikBengkel di PushHelper.kt. */
function topikBengkel(idBengkel) {
  return 'staf_' + idBengkel.replace(/[^A-Za-z0-9_-]/g, '_');
}

function idSah(id) {
  return typeof id === 'string' && /^[^/.]{1,64}$/.test(id);
}

function baruSaja(waktu) {
  const t = Date.parse(waktu || '');
  return !!t && Date.now() - t <= BATAS_UMUR_MS;
}

function isiPesan(booking, id) {
  const nama = teks(booking, 'vehicleName') || 'Kendaraan Anda';
  const plat = teks(booking, 'plateNumber');
  const mobil = plat ? `${nama} (${plat})` : nama;
  const jadwal = `${teks(booking, 'bookingDate')}, ${teks(booking, 'bookingTime')}`;
  switch (teks(booking, 'status')) {
    case 'DIKONFIRMASI':
      return { judul: 'Booking servis dikonfirmasi', isi: `Jadwal ${mobil}: ${jadwal}. Kode #${id}.` };
    case 'SEDANG_DISERVIS':
      return { judul: 'Mobil sedang dikerjakan', isi: `${mobil} sedang diservis.` };
    case 'SELESAI':
      return { judul: 'Servis selesai', isi: `${mobil} siap diambil.${poin(booking)}` };
    case 'DITOLAK':
      return { judul: 'Booking ditolak', isi: `Booking #${id} untuk ${mobil} tidak dapat diproses.` };
    case 'DIBATALKAN':
      return { judul: 'Booking dibatalkan', isi: `Booking #${id} untuk ${mobil} dibatalkan.` };
    default:
      return null;
  }
}

function poin(booking) {
  const jumlah = Number(booking.fields?.awardedPoints?.integerValue || 0);
  return jumlah > 0 ? ` Anda mendapat ${jumlah.toLocaleString('id-ID')} poin.` : '';
}

/** Ambil uid dari ID token. Keaslian token diperiksa Firestore saat token dipakai membaca. */
function uidDari(idToken) {
  try {
    const bagian = idToken.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(atob(bagian)).user_id || null;
  } catch {
    return null;
  }
}

/** Tukar kunci service account menjadi access token untuk FCM. */
async function tokenGoogle(akun) {
  const sekarang = Math.floor(Date.now() / 1000);
  const isi = `${b64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }))}.${b64url(
    JSON.stringify({
      iss: akun.client_email,
      scope: 'https://www.googleapis.com/auth/firebase.messaging',
      aud: 'https://oauth2.googleapis.com/token',
      iat: sekarang,
      exp: sekarang + 3600,
    }),
  )}`;

  const der = Uint8Array.from(
    atob(akun.private_key.replace(/-----[^-]+-----|\s/g, '')),
    (c) => c.charCodeAt(0),
  );
  const kunci = await crypto.subtle.importKey(
    'pkcs8', der, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign'],
  );
  const tanda = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', kunci, new TextEncoder().encode(isi));
  const jwt = `${isi}.${b64url(new Uint8Array(tanda))}`;

  const res = await fetch('https://oauth2.googleapis.com/token', {
    method: 'POST',
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: jwt,
    }),
  });
  if (!res.ok) throw new Error(`OAuth ${res.status}: ${await res.text()}`);
  return (await res.json()).access_token;
}

function b64url(data) {
  const bytes = typeof data === 'string' ? new TextEncoder().encode(data) : data;
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function teks(dokumen, field) {
  return dokumen.fields?.[field]?.stringValue || '';
}

function balas(status, pesan) {
  return new Response(JSON.stringify({ pesan }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}
