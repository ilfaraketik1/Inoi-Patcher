# A75 Patcher

**A75 Patcher** (`com.driver.patcher`) adalah tool patching 3-in-1 untuk **INOI A75 Elegance** (`MediaTek MT6789 / Mali-G57 MC2`). Tersedia sebagai **aplikasi Android (APK)** dan **web app** berbasis Node.js 22 + React/Vite.

> **Peringatan:** Memodifikasi partisi `vendor` atau `vendor_boot` berisiko menyebabkan bootloop/brick. Selalu simpan cadangan image asli (`vendor.img`, `vendor_boot.img`, dan `vbmeta.img`) sebelum melakukan flashing.

## Fitur (3 Tab)

### 1. Mesa (`ilfaraketik1/inoi-mesa`)
- Mengunduh dan memasang payload terbaru dari release [`inoi-a75-latest`](https://github.com/ilfaraketik1/inoi-mesa/releases/tag/inoi-a75-latest) (`mesa-inoi-a75-overlay.zip`: `libEGL_mesa.so`, `libGLESv1_CM_mesa.so`, `libGLESv2_mesa.so`, `libgallium_dri.so`, `vulkan.panvk.so`).
- Menggabungkan `payload/mesa/system.prop` (`ro.hardware.egl=mesa`, `ro.hardware.vulkan=panvk`) ke `vendor/build.prop`.
- Menyediakan pilihan **`ro.hwui.use_vulkan`**:
  - `Default` — tidak ditambahkan ke `build.prop`
  - `true` — aktifkan Vulkan untuk HWUI
  - `false` — paksa GLES untuk HWUI

### 2. R54 (`ilfaraketik1/inoi-r54`)
- Mengunduh dan memasang payload lengkap terbaru dari release [`r54p1-inoi-latest`](https://github.com/ilfaraketik1/inoi-r54/releases/tag/r54p1-inoi-latest) (`inoi-a75-payload-r54p1-packaged.zip`, 71 library Mali r54p1).
- Menggabungkan 12 YUV bucket (24 properti) dari `payload/r54/egl-yuv-buckets.prop` ke `vendor/build.prop`.
- Menambahkan 4 aturan SELinux `same_process_hal_file` dari `payload/r54/file_contexts.add` ke `vendor_file_contexts`.

### 3. OC Panel (OFox FT8725)
- Khusus modul **`panel-truly-ft8725-vdo-m9903.ko`** milik **INOI A75 Elegance** (tanpa dukungan/kode Advan X1 / ICNL9922).
- Mendukung mode **2 slot** (`60/120 Hz`), **3 slot** (`60/90/120 Hz`), dan **5 mode** (`30/60/90/120/144 Hz`).
- Validasi otomatis: bilangan bulat **30–240 Hz**, unik, dan berurutan naik.
- Kompresi/dekompresi blok LZ4 dengan verifikasi roundtrip serta mempertahankan ukuran partisi dan footer AVB.

### Web App (Node.js 22)
```bash
npm install
npm run dev      # http://0.0.0.0:3000
npm run build    # build production ke dist/
npm start        # jalankan server production (node server.ts)
```

Web server memakai toolchain native di `bin/Linux/x86_64/` (`extract.erofs`, `mkfs.erofs`, `simg2img`, `img2simg`, `mke2fs`, `e2fsdroid`) dan `debugfs` sistem.

## Prasyarat Flashing

- Bootloader terbuka (**unlocked bootloader**).
- File `vendor.img` / `vendor_boot.img` stok serta `vbmeta.img` yang cocok dengan build Anda.
- Disable verity saat flashing `vendor` hasil patch:

```bash
fastboot flash vbmeta --disable-verity --disable-verification vbmeta.img
fastboot flash vendor vendor_a75_mesa.img   # atau vendor_a75_r54.img
fastboot reboot
```

Untuk hasil OC Panel:

```bash
fastboot flash vendor_boot OFox_ft8725_60-90-120hz.img
fastboot reboot
```

## Kredit & Lisensi

- **Mesa payload**: [`ilfaraketik1/inoi-mesa`](https://github.com/ilfaraketik1/inoi-mesa)
- **Mali r54p1 payload**: [`ilfaraketik1/inoi-r54`](https://github.com/ilfaraketik1/inoi-r54)
- **Base patcher**: [`Inoi-Patcher`](https://github.com/ilfaraketik1/Inoi-Patcher) / `MaliVK13Patcher`
- **`extract.erofs`, `mkfs.erofs`**: [sekaiacg/erofs-utils](https://github.com/sekaiacg/erofs-utils) (GPL-2.0)
- **`simg2img`, `img2simg`, `mke2fs`, `e2fsdroid`**: [nmeum/android-tools](https://github.com/nmeum/android-tools) & e2fsprogs (GPL-2.0 / Apache-2.0)
- **Toolchain binaries**: [ColdWindScholar/MIO-KITCHEN-SOURCE](https://github.com/ColdWindScholar/MIO-KITCHEN-SOURCE) (AGPL-3.0)

Dilisensikan di bawah **AGPL-3.0** — lihat [LICENSE](LICENSE).
