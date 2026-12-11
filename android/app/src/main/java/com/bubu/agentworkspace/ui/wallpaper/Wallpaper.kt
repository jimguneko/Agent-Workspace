package com.bubu.agentworkspace.ui.wallpaper

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Wallpaper latar aplikasi (v1.2.2, keputusan Master 11 Des 2026):
 * 20 desain JPG samar (tengah terang kosong, detail di tepi/bawah)
 * yang bisa dipilih di Settings, plus slider opacity. Pilihan
 * tersimpan di DataStore yang sama dengan preferensi bahasa dan
 * langsung berlaku tanpa restart.
 *
 * Support semua resolusi (perintah Master): gambar digambar
 * fillMaxSize + ContentScale.Crop, jadi selalu memenuhi layar
 * penuh di HP kecil/besar, tablet portrait/landscape, dan
 * foldable — tanpa gepeng dan tanpa celah kosong di tepi.
 * Alignment dibias ke bawah (0.45) karena detail penting gambar
 * ada di bagian bawah; di rasio sangat lebar (tablet landscape)
 * bagian bawah tetap terlihat, yang terpotong bagian atas yang
 * memang kosong. Aset lebar maks 1080px (q80, total ~2,8 MiB).
 */
data class WallpaperOption(
    val id: Int,
    val assetPath: String,
    val nameId: String,
    val nameEn: String,
)

object Wallpapers {
    /** id 0 = tanpa wallpaper. */
    const val NONE_ID = 0
    const val DEFAULT_ID = 3 // Poodle Merah Muse
    /** Bawaan v1.5.1: 55% (dinaikkan dari 35% atas keputusan Master — 35% terlalu samar, sempat dikira tidak ada wallpaper). */
    const val DEFAULT_OPACITY = 0.55f
    /** Bawaan lama v1.2.2–v1.5.0, hanya untuk migrasi sekali jalan. */
    const val LEGACY_DEFAULT_OPACITY = 0.35f
    const val MAX_OPACITY = 0.8f

    val ALL: List<WallpaperOption> = listOf(
        WallpaperOption(1, "wallpapers/wp01.jpg", "Fajar Semarang", "Semarang Dawn"),
        WallpaperOption(2, "wallpapers/wp02.jpg", "Cahaya Pagi Gereja", "Church Morning Light"),
        WallpaperOption(3, "wallpapers/wp03.jpg", "Poodle Merah Muse", "Red Poodle Muse"),
        WallpaperOption(4, "wallpapers/wp04.jpg", "Dua Puluh Agen", "Twenty Agents"),
        WallpaperOption(5, "wallpapers/wp05.jpg", "Kampus Sekolah Biru", "Blue School Campus"),
        WallpaperOption(6, "wallpapers/wp06.jpg", "Kantor Jimmy x Muse", "Jimmy x Muse Office"),
        WallpaperOption(7, "wallpapers/wp07.jpg", "Laptop Waydroid", "Waydroid Laptop"),
        WallpaperOption(8, "wallpapers/wp08.jpg", "Misi Harian", "Daily Missions"),
        WallpaperOption(9, "wallpapers/wp09.jpg", "Gelembung Forum", "Forum Bubbles"),
        WallpaperOption(10, "wallpapers/wp10.jpg", "Vinyl & Piano Balada", "Vinyl & Ballad Piano"),
        WallpaperOption(11, "wallpapers/wp11.jpg", "Jalan Semarang–Solo", "Semarang–Solo Road"),
        WallpaperOption(12, "wallpapers/wp12.jpg", "Siluet Senja", "Sunset Silhouette"),
        WallpaperOption(13, "wallpapers/wp13.jpg", "Koleksi Perangkat", "Device Collection"),
        WallpaperOption(14, "wallpapers/wp14.jpg", "Cabang Kode & Build Hijau", "Code Branches & Green Build"),
        WallpaperOption(15, "wallpapers/wp15.jpg", "Desktop Cloud Box", "Cloud Box Desktop"),
        WallpaperOption(16, "wallpapers/wp16.jpg", "Folder Drive Sekolah", "School Drive Folders"),
        WallpaperOption(17, "wallpapers/wp17.jpg", "Palem Malam & Laut Badai", "Night Palm & Storm Sea"),
        WallpaperOption(18, "wallpapers/wp18.jpg", "Peta Rute Tiga Kota", "Three-City Route Map"),
        WallpaperOption(19, "wallpapers/wp19.jpg", "Matahari Terbit Mimpi Besar", "Big-Dream Sunrise"),
        WallpaperOption(20, "wallpapers/wp20.jpg", "Garis Waktu Chat Kita", "Our Chat Timeline"),
    )

    fun byId(id: Int): WallpaperOption? = ALL.firstOrNull { it.id == id }
}

object WallpaperSettings {
    val KEY_WALLPAPER_ID = intPreferencesKey("wallpaper_id")
    val KEY_WALLPAPER_OPACITY = floatPreferencesKey("wallpaper_opacity")
    /** Penanda migrasi opacity v1.5.1 sudah jalan (sekali saja). */
    val KEY_OPACITY_MIGRATED_V151 = booleanPreferencesKey("wallpaper_opacity_migrated_v151")

    fun idFlow(dataStore: DataStore<Preferences>): Flow<Int> =
        dataStore.data.map { it[KEY_WALLPAPER_ID] ?: Wallpapers.DEFAULT_ID }

    /**
     * Opacity efektif dari preferensi tersimpan. Instalasi lama yang
     * masih persis di bawaan lama 35% dan belum termigrasi langsung
     * terbaca 55%, jadi tampilan benar sejak frame pertama; pilihan
     * lain yang diatur Master sendiri tidak pernah ditimpa.
     */
    fun effectiveOpacity(prefs: Preferences): Float {
        val stored = prefs[KEY_WALLPAPER_OPACITY]
        val migrated = prefs[KEY_OPACITY_MIGRATED_V151] ?: false
        val value = when {
            stored == null -> Wallpapers.DEFAULT_OPACITY
            !migrated && kotlin.math.abs(stored - Wallpapers.LEGACY_DEFAULT_OPACITY) < 0.0001f ->
                Wallpapers.DEFAULT_OPACITY
            else -> stored
        }
        return value.coerceIn(0f, Wallpapers.MAX_OPACITY)
    }

    fun opacityFlow(dataStore: DataStore<Preferences>): Flow<Float> =
        dataStore.data.map { effectiveOpacity(it) }

    /**
     * Migrasi sekali jalan v1.5.1: nilai tersimpan yang persis
     * bawaan lama 35% dinaikkan ke 55% lalu penanda dipasang,
     * supaya pilihan Master sesudahnya (termasuk kembali ke 35%
     * lewat slider) tidak pernah diubah lagi.
     */
    suspend fun migrateOpacityIfNeeded(dataStore: DataStore<Preferences>) {
        dataStore.edit { prefs ->
            if (prefs[KEY_OPACITY_MIGRATED_V151] != true) {
                val stored = prefs[KEY_WALLPAPER_OPACITY]
                if (stored != null &&
                    kotlin.math.abs(stored - Wallpapers.LEGACY_DEFAULT_OPACITY) < 0.0001f
                ) {
                    prefs[KEY_WALLPAPER_OPACITY] = Wallpapers.DEFAULT_OPACITY
                }
                prefs[KEY_OPACITY_MIGRATED_V151] = true
            }
        }
    }

    suspend fun setId(dataStore: DataStore<Preferences>, id: Int) {
        dataStore.edit { it[KEY_WALLPAPER_ID] = id }
    }

    suspend fun setOpacity(dataStore: DataStore<Preferences>, opacity: Float) {
        dataStore.edit {
            it[KEY_WALLPAPER_OPACITY] = opacity.coerceIn(0f, Wallpapers.MAX_OPACITY)
            // Pilihan eksplisit Master: migrasi tidak boleh menimpanya.
            it[KEY_OPACITY_MIGRATED_V151] = true
        }
    }
}


/**
 * Kartu sedikit tembus pandang (v1.2.3 poin 1, diperkuat
 * v1.5.2 poin 2): saat wallpaper aktif, surface kartu alpha
 * 0.85 supaya wallpaper lebih terasa, termasuk di layar lebar
 * yang kartunya besar. Wallpaper sendiri sangat samar (tengah
 * terang) dan opacity latar maks 80%, jadi kontras teks di
 * atas kartu 0.85 tetap tinggi. Dialog lebih opak (0.92)
 * karena berisi form. Tanpa wallpaper, kartu kembali opak
 * penuh (alpha 1).
 */
val LocalCardAlpha = compositionLocalOf { 1f }
val LocalDialogAlpha = compositionLocalOf { 1f }

@Composable
fun translucentCardColors(
    base: Color = MaterialTheme.colorScheme.surfaceVariant,
): CardColors = CardDefaults.cardColors(
    containerColor = base.copy(alpha = LocalCardAlpha.current),
)

/**
 * Decode aset JPG dengan sampling supaya tidak OOM: hasil decode
 * lebarnya kira-kira <= [maxWidthPx]. Dipakai untuk latar
 * (1080) dan thumbnail grid (256). Null bila aset gagal dibaca —
 * UI tetap jalan tanpa wallpaper.
 */
fun decodeWallpaperBitmap(context: Context, assetPath: String, maxWidthPx: Int): ImageBitmap? =
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidthPx) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, options) }
            ?.asImageBitmap()
    } catch (_: Exception) {
        null
    }

@Composable
fun rememberWallpaperBitmap(assetPath: String, maxWidthPx: Int): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, assetPath, maxWidthPx) {
        value = withContext(Dispatchers.IO) {
            decodeWallpaperBitmap(context.applicationContext, assetPath, maxWidthPx)
        }
    }
    return bitmap
}

/**
 * Latar seluruh aplikasi: warna surface tema di dasar, wallpaper
 * samar di atasnya dengan opacity pilihan Master, lalu konten
 * aplikasi. Konten di atasnya (Scaffold, Surface overlay) harus
 * transparan supaya wallpaper terlihat; kartu sedikit tembus
 * (LocalCardAlpha) supaya wallpaper terasa di seluruh layar
 * tanpa mengorbankan keterbacaan.
 */
@Composable
fun WallpaperBackground(
    dataStore: DataStore<Preferences>,
    content: @Composable () -> Unit,
) {
    LaunchedEffect(dataStore) { WallpaperSettings.migrateOpacityIfNeeded(dataStore) }
    val wallpaperId by WallpaperSettings.idFlow(dataStore)
        .collectAsState(initial = Wallpapers.DEFAULT_ID)
    val opacity by WallpaperSettings.opacityFlow(dataStore)
        .collectAsState(initial = Wallpapers.DEFAULT_OPACITY)
    val option = Wallpapers.byId(wallpaperId)
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (option != null && opacity > 0f) {
            val bitmap = rememberWallpaperBitmap(option.assetPath, maxWidthPx = 1080)
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alignment = BiasAlignment(horizontalBias = 0f, verticalBias = 0.45f),
                    alpha = opacity,
                )
            }
        }
        val wallpaperActive = option != null && opacity > 0f
        CompositionLocalProvider(
            LocalCardAlpha provides if (wallpaperActive) 0.85f else 1f,
            LocalDialogAlpha provides if (wallpaperActive) 0.92f else 1f,
        ) {
            content()
        }
    }
}
