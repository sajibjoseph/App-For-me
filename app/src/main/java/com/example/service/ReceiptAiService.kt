package com.example.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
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
    val storeLocation: String?,
    val lineItems: List<ExpenseLineItem>
)

class ReceiptAiService {

    private val receiptSchema = Schema.obj(
        properties = mapOf(
            "merchant" to Schema.string(description = "Store, landlord, utility provider, or merchant name"),
            "title" to Schema.string(description = "Short clean expense title for a roommate ledger"),
            "totalAmount" to Schema.double(description = "Final grand total paid as a decimal number"),
            "category" to Schema.enumeration(
                values = listOf("HOUSE_RENT", "ELECTRICITY", "INTERNET", "FOOD_GROCERIES", "OTHER"),
                description = "Best matching household expense category"
            ),
            "purchaseDate" to Schema.string(
                description = "Date printed on receipt if visible, formatted like Nov 28, 2026",
                nullable = true
            ),
            "storeLocation" to Schema.string(
                description = "City, street, or branch address printed on receipt if visible",
                nullable = true
            ),
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Item name"),
                        "price" to Schema.double(description = "Item price as decimal number")
                    )
                ),
                description = "Line items listed on the receipt"
            )
        ),
        optionalProperties = listOf("purchaseDate", "storeLocation")
    )

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = receiptSchema
            }
        )
    }

    suspend fun analyzeReceipt(bitmap: Bitmap): Result<ParsedReceiptResult> {
        return try {
            val scaledForAi = downscaleBitmap(bitmap, maxDimension = 1280)
            val response = withTimeout(60_000L) {
                model.generateContent(
                    content {
                        image(scaledForAi)
                        text(
                            "Extract the store/merchant name, a short expense title, the final grand total paid, " +
                                "the matching category (HOUSE_RENT, ELECTRICITY, INTERNET, FOOD_GROCERIES, or OTHER), " +
                                "optional printed receipt date, optional store address/location, and purchased line items. " +
                                "Use FOOD_GROCERIES for grocery stores, supermarkets, markets, or food purchases."
                        )
                    }
                )
            }
            val rawJson = response.text
                ?: return Result.failure(IllegalStateException("Gemini returned an empty response for this receipt."))

            val json = JSONObject(rawJson)
            val merchant = json.optString("merchant", "").trim()
            val title = json.optString("title", "").trim().ifBlank { merchant.ifBlank { "Shared Purchase" } }
            val totalAmount = json.optDouble("totalAmount", 0.0)
            val totalCents = (totalAmount * 100.0).roundToLong().coerceAtLeast(0L)
            val category = ExpenseCategory.fromRaw(json.optString("category", "FOOD_GROCERIES"))
            val purchaseDate = json.optString("purchaseDate", "").trim().takeIf { it.isNotBlank() && it != "null" }
            val storeLocation = json.optString("storeLocation", "").trim().takeIf { it.isNotBlank() && it != "null" }

            val itemsArray = json.optJSONArray("items")
            val lineItems = buildList {
                if (itemsArray != null) {
                    for (i in 0 until minOf(itemsArray.length(), 40)) {
                        val obj = itemsArray.optJSONObject(i) ?: continue
                        val itemName = obj.optString("name", "").trim()
                        val itemPrice = obj.optDouble("price", 0.0)
                        val itemCents = (itemPrice * 100.0).roundToLong().coerceAtLeast(0L)
                        if (itemName.isNotBlank()) {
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
                    storeLocation = storeLocation?.take(140),
                    lineItems = lineItems
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Receipt AI analysis timed out", e)
            Result.failure(IllegalStateException("Receipt scan timed out after 60 seconds. You can retry or enter the total manually."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Receipt AI analysis failed", e)
            Result.failure(e)
        }
    }

    suspend fun loadBitmapFromUri(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight)
            var sampleSize = 1
            while (maxSide / sampleSize > 1600) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode receipt image URI", e)
            null
        }
    }

    suspend fun compressReceiptForFirestore(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        val archiveBitmap = downscaleBitmap(bitmap, maxDimension = 760)
        var quality = 68
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            archiveBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            quality -= 12
        } while (bytes.size > 320_000 && quality >= 28)
        Base64.encodeToString(bytes, Base64.NO_WRAP)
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
