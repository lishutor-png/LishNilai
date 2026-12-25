# Panduan Build & Rilis — LishNilai V2

Dokumen singkat untuk membangun APK pengujian (**Debug**) dan APK rilis bertanda tangan (**Release**) tanpa menyimpan password atau keystore di dalam repository publik.

## 1. Versi & Konfigurasi
- `applicationId`: `com.aistudio.lishnilai.app`
- `versionCode`: `2`
- `versionName`: `2.0.0`
- Versi Database Room: `4` (migrasi non-destruktif `2→3` dan `3→4`, tanpa `fallbackToDestructiveMigration`)

## 2. Lokasi File APK Hasil Build
- **Debug APK**: `app/build/outputs/apk/debug/app-debug.apk`
- **Release APK**: `app/build/outputs/apk/release/app-release.apk`

## 3. Build Lokal (Command Line)
### Pengujian Unit & Migrasi
```bash
./gradlew :app:testDebugUnitTest
```

### Debug APK (Untuk Pengujian)
```bash
./gradlew :app:assembleDebug
```

### Signed Release APK (Aman via Environment Variables)
Buat upload keystore (jika belum ada):
```bash
keytool -genkeypair -v -keystore my-upload-key.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
```
*Simpan file `my-upload-key.jks` dan passwordnya di tempat aman — jangan pernah commit ke Git!*

Bangun Release APK dengan environment variables:
```bash
KEYSTORE_PATH=/path/aman/my-upload-key.jks \
STORE_PASSWORD="password_keystore_anda" \
KEY_PASSWORD="password_key_anda" \
./gradlew :app:assembleRelease
```

## 4. Build Otomatis via GitHub Actions
Workflow tersedia di `.github/workflows/android.yml` dan otomatis berjalan pada `push`/`pull_request` ke `main`/`master`, atau manual lewat tab **Actions → Android Build APK → Run workflow**.

Workflow selalu:
1. Menjalankan unit test (`:app:testDebugUnitTest`)
2. Membangun dan mengunggah artifact **LishNilai-Debug-APK**

Untuk mengaktifkan build **LishNilai-Release-APK** otomatis di GitHub Actions, tambahkan **GitHub Secrets** berikut di **Settings → Secrets and variables → Actions**:
- `RELEASE_KEYSTORE_BASE64`: isi base64 dari file `.jks` Anda (`base64 -w 0 my-upload-key.jks`)
- `RELEASE_STORE_PASSWORD`: password keystore
- `RELEASE_KEY_PASSWORD`: password key alias `upload`

Keystore sementara selalu dihapus otomatis pada akhir job (`if: always()`).
