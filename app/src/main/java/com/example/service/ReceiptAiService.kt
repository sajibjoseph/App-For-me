package com.example.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseLineItem
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToLong

private const val TAG = "ReceiptAiService"

data class ParsedReceiptResult(
    val title: String,
    val merchant: String,
    val totalCents: Long,
    val category: ExpenseCategory,
    val purchaseDate: String?,
    val purchaseTime: String?,
    val storeLocation: String?,
    val lineItems: List<ExpenseLineItem>
)

class ReceiptAiService {

    private val receiptSchema = Schema.obj(
        properties = mapOf(
            "merchant" to Schema.string(description = "Store name"),
            "title" to Schema.string(description = "Short 2-3 word title"),
            "totalAmount" to Schema.double(description = "Final grand total paid as a number"),
            "category" to Schema.enumeration(
                values = listOf("HOUSE_RENT", "ELECTRICITY", "INTERNET", "FOOD_GROCERIES", "OTHER"),
                description = "Category"
            ),
            "purchaseDate" to Schema.string(
                description = "Receipt date like Nov 28, 2026",
                nullable = true
            ),
            "purchaseTime" to Schema.string(
                description = "Receipt time like 2:45 PM",
                nullable = true
            ),
            "storeLocation" to Schema.string(
                description = "City or short store address",
                nullable = true
            ),
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Item name"),
                        "price" to Schema.double(description = "Item price")
                    )
                ),
                description = "Up to 8 main items"
            )
        ),
        optionalProperties = listOf("purchaseDate", "purchaseTime", "storeLocation", "items")
    )

    // Ultra-fast Gemini 3.5 Flash-Lite with tight token budget for 1-3s receipt OCR
    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                temperature = 0.0f
                maxOutputTokens = 384
                responseMimeType = "application/json"
                responseSchema = receiptSchema
            }
        )
    }

    suspend fun analyzeReceipt(bitmap: Bitmap): Result<ParsedReceiptResult> {
        return try {
            // Compress to a lightweight ~40-65KB JPEG so upload + vision tokenization is instant
            val jpegBytes = withContext(Dispatchers.Default) {
                val scaled = downscaleBitmap(bitmap, maxDimension = 640)
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 68, out)
                out.toByteArray()
            }

            val response = withTimeout(30_000L) {
                model.generateContent(
                    content {
                        inlineData(jpegBytes, "image/jpeg")
                        text(
                            "Fast receipt OCR. Return merchant, short title, grand totalAmount, " +
                                "category (HOUSE_RENT, ELECTRICITY, INTERNET, FOOD_GROCERIES, OTHER), " +
                                "optional purchaseDate, purchaseTime, storeLocation, and up to 8 main items."
                        )
                    }
                )
            }
            val rawText = response.text?.trim()
                ?: return Result.failure(IllegalStateException("OCR returned an empty response. Tap Retry or enter total manually."))

            val cleanJson = stripCodeFence(rawText)
            val json = JSONObject(cleanJson)
            val merchant = json.optString("merchant", "").trim().takeIf { it != "null" }.orEmpty()
            val title = json.optString("title", "").trim()
                .takeIf { it.isNotBlank() && it != "null" }
                ?: merchant.ifBlank { "Shared Purchase" }
            val totalCents = parseSafeCents(json, "totalAmount")
            val category = ExpenseCategory.fromRaw(json.optString("category", "FOOD_GROCERIES"))
            val purchaseDate = json.optString("purchaseDate", "").trim().takeIf { it.isNotBlank() && it != "null" }
            val purchaseTime = json.optString("purchaseTime", "").trim().takeIf { it.isNotBlank() && it != "null" }
            val storeLocation = json.optString("storeLocation", "").trim().takeIf { it.isNotBlank() && it != "null" }

            val itemsArray = json.optJSONArray("items")
            val lineItems = buildList {
                if (itemsArray != null) {
                    for (i in 0 until minOf(itemsArray.length(), 10)) {
                        val obj = itemsArray.optJSONObject(i) ?: continue
                        val itemName = obj.optString("name", "").trim()
                        val itemCents = parseSafeCents(obj, "price")
                        if (itemName.isNotBlank() && itemName != "null") {
                            add(ExpenseLineItem(name = itemName.take(80), amountCents = itemCents))
                        }
                    }
                }
            }

            Result.success(
                ParsedReceiptResult(
                    title = title.take(100),
                    merchant = merchant.take(100),
                    totalCents = totalCents,
                    category = category,
                    purchaseDate = purchaseDate?.take(80),
                    purchaseTime = purchaseTime?.take(40),
                    storeLocation = storeLocation?.take(140),
                    lineItems = lineItems
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Receipt OCR timed out", e)
            Result.failure(IllegalStateException("Receipt OCR timed out. Tap Re-scan or enter the total manually."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Receipt OCR failed", e)
            Result.failure(e)
        }
    }

    suspend fun loadBitmapFromUri(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val orientation = try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight)
            var sampleSize = 1
            while (maxSide / sampleSize > 1080) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@withContext null

            rotateBitmapForExif(rawBitmap, orientation)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode receipt image URI", e)
            null
        }
    }

    suspend fun compressReceiptForFirestore(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        val archiveBitmap = downscaleBitmap(bitmap, maxDimension = 720)
        var quality = 65
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            archiveBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            quality -= 12
        } while (bytes.size > 280_000 && quality >= 28)
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun rotateBitmapForExif(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: Exception) {
            bitmap
        }
    }

    private fun parseSafeCents(json: JSONObject, key: String): Long {
        if (!json.has(key) || json.isNull(key)) return 0L
        val raw = json.opt(key)
        val amount = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.replace(Regex("[^0-9.-]"), "").toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
        if (!amount.isFinite() || amount <= 0.0) return 0L
        return (amount * 100.0).roundToLong().coerceAtLeast(0L)
    }

    private fun stripCodeFence(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val endFence = trimmed.lastIndexOf("```")
        return if (firstNewline in 0 until endFence) {
            trimmed.substring(firstNewline + 1, endFence).trim()
        } else {
            trimmed
        }
    }

    private fun downscaleBitmap(source: Bitmap, maxDimension: Int): Bitmap {
        val largest = max(source.width, source.height)
        if (largest <= maxDimension) return source
        val scale = maxDimension.toFloat() / largest.toFloat()
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }
}
