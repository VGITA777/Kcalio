package com.kcalio.app.data.ai

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class EncodedMealImage(
    val mimeType: String,
    val base64Data: String,
    val widthPx: Int,
    val heightPx: Int,
    val byteSize: Int,
)

data class ScaledDimensions(
    val width: Int,
    val height: Int,
)

class ImagePreprocessingException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

interface ImagePreprocessor {
    suspend fun prepareImage(uriString: String): EncodedMealImage
}

internal fun calculateScaledDimensions(
    width: Int,
    height: Int,
    maxEdgePx: Int = AndroidImagePreprocessor.MAX_EDGE_PX,
): ScaledDimensions {
    require(width > 0) { "width must be > 0, got $width" }
    require(height > 0) { "height must be > 0, got $height" }
    require(maxEdgePx > 0) { "maxEdgePx must be > 0, got $maxEdgePx" }

    val longestEdge = max(width, height)
    if (longestEdge <= maxEdgePx) {
        return ScaledDimensions(width = width, height = height)
    }

    return if (width >= height) {
        val scaledHeight = ((height.toDouble() * maxEdgePx.toDouble()) / width.toDouble())
            .roundToInt()
            .coerceIn(1, maxEdgePx)
        ScaledDimensions(width = maxEdgePx, height = scaledHeight)
    } else {
        val scaledWidth = ((width.toDouble() * maxEdgePx.toDouble()) / height.toDouble())
            .roundToInt()
            .coerceIn(1, maxEdgePx)
        ScaledDimensions(width = scaledWidth, height = maxEdgePx)
    }
}

internal fun calculateInSampleSize(
    width: Int,
    height: Int,
    maxEdgePx: Int = AndroidImagePreprocessor.MAX_EDGE_PX,
): Int {
    require(width > 0) { "width must be > 0, got $width" }
    require(height > 0) { "height must be > 0, got $height" }
    require(maxEdgePx > 0) { "maxEdgePx must be > 0, got $maxEdgePx" }

    var inSampleSize = 1
    val longestEdge = max(width, height)
    val shortestEdge = min(width, height)
    while ((longestEdge / (inSampleSize * 2)) >= maxEdgePx &&
        (shortestEdge / (inSampleSize * 2)) >= 1
    ) {
        inSampleSize *= 2
    }
    return inSampleSize
}

internal suspend fun executeImagePreparation(
    uriString: String,
    defaultDispatcher: CoroutineDispatcher,
    processor: (String) -> EncodedMealImage,
): EncodedMealImage {
    if (uriString.isBlank()) {
        throw ImagePreprocessingException("Image URI is blank.")
    }
    return try {
        withContext(defaultDispatcher) {
            processor(uriString)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: ImagePreprocessingException) {
        throw e
    } catch (e: SecurityException) {
        throw ImagePreprocessingException("Permission denied while reading photo.", e)
    } catch (e: FileNotFoundException) {
        throw ImagePreprocessingException("Selected photo could not be found.", e)
    } catch (e: IllegalArgumentException) {
        throw ImagePreprocessingException("Invalid photo URI.", e)
    } catch (e: IOException) {
        throw ImagePreprocessingException("Failed to read selected photo.", e)
    } catch (e: OutOfMemoryError) {
        throw ImagePreprocessingException("Photo is too large to process.", e)
    } catch (e: RuntimeException) {
        throw ImagePreprocessingException("Could not decode or scale selected photo.", e)
    }
}

class AndroidImagePreprocessor(
    context: Context,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ImagePreprocessor {

    private val appContext = context.applicationContext

    override suspend fun prepareImage(uriString: String): EncodedMealImage =
        executeImagePreparation(
            uriString = uriString,
            defaultDispatcher = defaultDispatcher,
        ) { rawUri ->
            val uri = rawUri.toUri()
            val resolver = appContext.contentResolver
            val orientation = readExifOrientation(resolver, uri)

            val bounds = readImageBounds(resolver, uri)
            val sampleSize = calculateInSampleSize(
                width = bounds.width,
                height = bounds.height,
                maxEdgePx = MAX_EDGE_PX,
            )

            val decodedBitmap = decodeSampledBitmap(resolver, uri, sampleSize)
            var workingBitmap: Bitmap? = null
            var finalBitmap: Bitmap? = null
            try {
                workingBitmap = applyExifOrientation(decodedBitmap, orientation)
                if (workingBitmap !== decodedBitmap && !decodedBitmap.isRecycled) {
                    decodedBitmap.recycle()
                }

                val target = calculateScaledDimensions(
                    width = workingBitmap.width,
                    height = workingBitmap.height,
                    maxEdgePx = MAX_EDGE_PX,
                )

                finalBitmap = if (
                    workingBitmap.width != target.width ||
                    workingBitmap.height != target.height
                ) {
                    workingBitmap.scale(target.width, target.height)
                } else {
                    workingBitmap
                }
                if (finalBitmap !== workingBitmap && !workingBitmap.isRecycled) {
                    workingBitmap.recycle()
                }

                val jpegBytes = ByteArrayOutputStream().use { out ->
                    val compressed = finalBitmap.compress(
                        Bitmap.CompressFormat.JPEG,
                        JPEG_QUALITY,
                        out,
                    )
                    if (!compressed) {
                        throw ImagePreprocessingException("Failed to JPEG-compress meal photo.")
                    }
                    out.toByteArray()
                }

                if (jpegBytes.isEmpty()) {
                    throw ImagePreprocessingException("Compressed meal photo is empty.")
                }

                val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
                EncodedMealImage(
                    mimeType = JPEG_MIME_TYPE,
                    base64Data = base64,
                    widthPx = target.width,
                    heightPx = target.height,
                    byteSize = jpegBytes.size,
                )
            } finally {
                if (finalBitmap != null && !finalBitmap.isRecycled) {
                    finalBitmap.recycle()
                }
                if (workingBitmap != null && workingBitmap !== finalBitmap && !workingBitmap.isRecycled) {
                    workingBitmap.recycle()
                }
                if (!decodedBitmap.isRecycled && decodedBitmap !== workingBitmap && decodedBitmap !== finalBitmap) {
                    decodedBitmap.recycle()
                }
            }
        }

    private fun readExifOrientation(resolver: ContentResolver, uri: Uri): Int {
        return try {
            resolver.openInputStream(uri)?.use { stream ->
                try {
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                } catch (_: IOException) {
                    ExifInterface.ORIENTATION_NORMAL
                }
            } ?: throw ImagePreprocessingException("Unable to open selected photo stream.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImagePreprocessingException) {
            throw e
        } catch (e: SecurityException) {
            throw ImagePreprocessingException("Permission denied while reading photo.", e)
        } catch (e: FileNotFoundException) {
            throw ImagePreprocessingException("Selected photo could not be found.", e)
        } catch (e: IllegalArgumentException) {
            throw ImagePreprocessingException("Invalid photo URI.", e)
        } catch (e: IOException) {
            throw ImagePreprocessingException("Failed to read selected photo.", e)
        }
    }

    private fun readImageBounds(resolver: ContentResolver, uri: Uri): ScaledDimensions {
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        try {
            val stream = resolver.openInputStream(uri)
                ?: throw ImagePreprocessingException("Unable to open selected photo stream.")
            stream.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImagePreprocessingException) {
            throw e
        } catch (e: SecurityException) {
            throw ImagePreprocessingException("Permission denied while reading photo.", e)
        } catch (e: FileNotFoundException) {
            throw ImagePreprocessingException("Selected photo could not be found.", e)
        } catch (e: IllegalArgumentException) {
            throw ImagePreprocessingException("Invalid photo URI.", e)
        } catch (e: IOException) {
            throw ImagePreprocessingException("Failed to read photo dimensions.", e)
        }

        if (options.outWidth <= 0 || options.outHeight <= 0) {
            throw ImagePreprocessingException("Selected file is not a valid image.")
        }
        return ScaledDimensions(width = options.outWidth, height = options.outHeight)
    }

    private fun decodeSampledBitmap(
        resolver: ContentResolver,
        uri: Uri,
        sampleSize: Int,
    ): Bitmap {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            } ?: throw ImagePreprocessingException("Unable to decode selected photo.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImagePreprocessingException) {
            throw e
        } catch (e: SecurityException) {
            throw ImagePreprocessingException("Permission denied while reading photo.", e)
        } catch (e: FileNotFoundException) {
            throw ImagePreprocessingException("Selected photo could not be found.", e)
        } catch (e: IllegalArgumentException) {
            throw ImagePreprocessingException("Invalid photo URI.", e)
        } catch (e: IOException) {
            throw ImagePreprocessingException("Failed to decode selected photo.", e)
        } catch (e: OutOfMemoryError) {
            throw ImagePreprocessingException("Photo is too large to decode.", e)
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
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
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    companion object {
        const val MAX_EDGE_PX = 1024
        const val JPEG_QUALITY = 80
        const val JPEG_MIME_TYPE = "image/jpeg"
    }
}
