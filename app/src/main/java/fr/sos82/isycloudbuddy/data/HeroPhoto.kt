package fr.sos82.isycloudbuddy.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * Photo de maison personnalisée du Hero (v0.3.13).
 *
 * 100 % locale : la photo choisie dans la galerie est copiée
 * dans le stockage privé de l'application, recadrée au format
 * du Hero, ré-encodée en JPEG (les métadonnées EXIF, dont la
 * position GPS éventuelle, ne sont pas conservées) et n'est
 * jamais envoyée nulle part. Suppression possible à tout
 * moment, retour à l'illustration par défaut.
 */
object HeroPhoto {
    /** Ratio du Hero (illustration 832×730). */
    const val ASPECT = 832f / 730f
    private val store = LocalPhoto("hero_photo.jpg", ASPECT)
    fun file(context: Context): File = store.file(context)
    fun exists(context: Context): Boolean = store.exists(context)
    fun load(context: Context): Bitmap? = store.load(context)
    fun delete(context: Context) = store.delete(context)
    fun import(context: Context, uri: Uri): Long? =
        store.import(context, uri)
    fun rotate90(context: Context): Long? =
        store.rotate90(context)
}

/**
 * Photo du véhicule de la page Borne (v0.3.14) : même
 * traitement 100 % local que la photo maison (EXIF appliquée,
 * recadrage centré, ré-encodage sans métadonnées ni GPS,
 * jamais envoyée, aucune photo personnelle embarquée).
 * Ratio bandeau en tête du module Borne.
 */
object VehiclePhoto {
    const val ASPECT = 1.6f
    private val store = LocalPhoto("vehicle_photo.jpg", ASPECT)
    fun file(context: Context): File = store.file(context)
    fun exists(context: Context): Boolean = store.exists(context)
    fun load(context: Context): Bitmap? = store.load(context)
    fun delete(context: Context) = store.delete(context)
    fun import(context: Context, uri: Uri): Long? =
        store.import(context, uri)
    fun rotate90(context: Context): Long? =
        store.rotate90(context)
}

/** Stockage photo locale partagé maison/véhicule. */
private class LocalPhoto(
    private val fileName: String,
    private val aspect: Float,
) {
    private val maxWidth = 1600

    fun file(context: Context): File =
        File(context.filesDir, fileName)

    fun exists(context: Context): Boolean = file(context).exists()

    /** Charge la photo locale, null si absente ou illisible. */
    fun load(context: Context): Bitmap? {
        val target = file(context)
        if (!target.exists()) return null
        return try {
            BitmapFactory.decodeFile(target.absolutePath)
        } catch (e: Exception) {
            null
        }
    }

    fun delete(context: Context) {
        try {
            file(context).delete()
        } catch (e: Exception) {
            // Rien à faire : l'illustration par défaut reprend.
        }
    }

    /**
     * Importe la photo choisie : orientation EXIF appliquée,
     * réduction à [maxWidth] px, recadrage centré au ratio du
     * Hero, ré-encodage JPEG sans métadonnées.
     * Renvoie l'horodatage d'import, ou null si illisible.
     */
    fun import(context: Context, uri: Uri): Long? {
        val resolver = context.contentResolver
        val orientation = try {
            resolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        try {
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
        } catch (e: Exception) {
            return null
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
        }
        val decoded = try {
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, options)
            }
        } catch (e: Exception) {
            null
        } ?: return null
        val oriented = applyOrientation(decoded, orientation)
        val cropped = centerCrop(oriented)
        return save(context, cropped)
    }

    /** Pivoter la photo de 90° (secours si l'orientation est fausse). */
    fun rotate90(context: Context): Long? {
        val current = load(context) ?: return null
        val matrix = Matrix().apply { postRotate(90f) }
        val rotated = Bitmap.createBitmap(
            current, 0, 0, current.width, current.height, matrix, true,
        )
        return save(context, centerCrop(rotated))
    }

    private fun save(context: Context, bitmap: Bitmap): Long? {
        val scaled = if (bitmap.width > maxWidth) {
            val height = (maxWidth / aspect).toInt()
            Bitmap.createScaledBitmap(bitmap, maxWidth, height, true)
        } else {
            bitmap
        }
        return try {
            FileOutputStream(file(context)).use { output ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, output)
            }
            System.currentTimeMillis()
        } catch (e: Exception) {
            null
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL ->
                matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(
            bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true,
        )
    }

    /** Recadrage centré au ratio du Hero. */
    private fun centerCrop(bitmap: Bitmap): Bitmap {
        val currentAspect = bitmap.width.toFloat() / bitmap.height
        return if (currentAspect > aspect) {
            val width = (bitmap.height * aspect).toInt()
            Bitmap.createBitmap(
                bitmap, (bitmap.width - width) / 2, 0, width, bitmap.height,
            )
        } else {
            val height = (bitmap.width / aspect).toInt()
            Bitmap.createBitmap(
                bitmap, 0, (bitmap.height - height) / 2, bitmap.width, height,
            )
        }
    }
}
