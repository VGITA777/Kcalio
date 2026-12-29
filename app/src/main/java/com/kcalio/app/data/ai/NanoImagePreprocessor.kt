package com.kcalio.app.data.ai

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException

interface NanoMealImage : AutoCloseable

class AndroidNanoMealImage(
    val bitmap: Bitmap,
) : NanoMealImage {
    override fun close() {
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
    }
}

interface NanoImagePreprocessor {
    suspend fun prepareImageForNano(uriString: String): NanoMealImage
}

class AndroidNanoImagePreprocessor(
    context: Context,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : NanoImagePreprocessor {

    private val appContext = context.applicationContext

    override suspend fun prepareImageForNano(uriString: String): NanoMealImage {
        if (uriString.isBlank()) {
            throw ImagePreprocessingException("Image URI is blank.")
        }
        return try {
            withContext(defaultDispatcher) {
                prepareInternal(uriString)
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

    private fun prepareInternal(rawUri: String): AndroidNanoMealImage {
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
        var scaledBitmap: Bitmap? = null
        var softwareBitmap: Bitmap? = null
        var returnedBitmap: Bitmap? = null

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

            scaledBitmap = if (
                workingBitmap.width != target.width ||
                workingBitmap.height != target.height
            ) {
                workingBitmap.scale(target.width, target.height)
            } else {
                workingBitmap
            }
            if (scaledBitmap !== workingBitmap && !workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }

            softwareBitmap = if (scaledBitmap.config != Bitmap.Config.ARGB_8888) {
                scaledBitmap.copy(Bitmap.Config.ARGB_8888, false)
                    ?: throw ImagePreprocessingException("Failed to convert photo to ARGB_8888.")
            } else {
                scaledBitmap
            }
            if (softwareBitmap !== scaledBitmap && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }

            returnedBitmap = softwareBitmap
            return AndroidNanoMealImage(softwareBitmap)
        } finally {
            if (softwareBitmap != null && softwareBitmap !== returnedBitmap && !softwareBitmap.isRecycled) {
                softwareBitmap.recycle()
            }
            if (scaledBitmap != null && scaledBitmap !== returnedBitmap && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }
            if (workingBitmap != null && workingBitmap !== returnedBitmap && !workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
            if (!decodedBitmap.isRecycled && decodedBitmap !== returnedBitmap) {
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
            inMutable = false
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
        const val MAX_EDGE_PX = AndroidImagePreprocessor.MAX_EDGE_PX
    }
}
