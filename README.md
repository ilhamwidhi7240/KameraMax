# KameraMax v2

Aplikasi kamera Android (CameraX) khusus Tecno Camon 40 (CM5). Di HP lain app menampilkan
layar pemblokiran.

## Fitur
- Foto resolusi maksimal, video 4K/FHD/HD, HDR / Malam / Wajah / Potret (kalau didukung HP)
- Zoom halus: target, durasi, kurva halus atau linear (panel ZOOM)
- Mode Pro: ISO, rana, fokus manual, white balance, profil datar mirip log (panel PRO)
- Filter warna dan LUT .cube untuk foto (panel FILTER). Tekan lama chip LUT untuk ganti file
- Zoom cubit, fokus sentuh, exposure, timer, grid, senter untuk video

Hasil disimpan di Pictures/KameraMax dan Movies/KameraMax.

## Cara build APK
1. Pertama kali: upload semua isi folder ini ke repo GitHub (termasuk folder `.github`).
2. Buka tab **Actions**, pilih **Build APK**, lalu **Run workflow** (atau otomatis saat push).
3. Setelah hijau, unduh artifact `KameraMax-apk`, ekstrak, install `KameraMax.apk`.

## Update lewat zip
Upload file `.zip` proyek baru ke folder utama repo (Add file, Upload files). Workflow akan
membongkarnya, menimpa file proyek, menghapus zip-nya, lalu build APK otomatis.
Catatan: file di `.github/workflows` tidak ikut tertimpa, dan file lama yang sudah dihapus
di versi baru tidak ikut terhapus.
