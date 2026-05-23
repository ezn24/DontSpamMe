package io.github.ezn24.dontspammeau.network

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

data class SpamCheckResult(
    val isSpam: Boolean,
    val carrier: String = "Unknown",
    val lineType: String = "Unknown",
    val comments: String = "",
    val source: String = "",
    val score: Int = 0
)

class SpamScraper {

    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()

    private val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    /**
     * Check if a phone number is spam by querying configured online API services.
     */
    fun checkNumberOnline(
        number: String,
        useVeriphone: Boolean,
        veriphoneKey: String,
        useReverseAu: Boolean,
        reverseAuKey: String,
        useUnknownPhone: Boolean
    ): SpamCheckResult {
        
        // Clean number: remove spaces, brackets, hyphens
        val cleanedNumber = number.replace(Regex("[()\\s\\-]"), "")
        Log.d("SpamScraper", "Checking online: $cleanedNumber")

        // 1. Check Veriphone API
        if (useVeriphone && veriphoneKey.isNotEmpty()) {
            val veriphoneResult = checkVeriphone(cleanedNumber, veriphoneKey)
            if (veriphoneResult != null) {
                Log.d("SpamScraper", "Veriphone checked: isSpam=${veriphoneResult.isSpam}")
                if (veriphoneResult.isSpam) return veriphoneResult
            }
        }

        // 2. Check Reverse Australia API or Scraping
        if (useReverseAu) {
            if (reverseAuKey.isNotEmpty()) {
                val raResult = checkReverseAustraliaApi(cleanedNumber, reverseAuKey)
                if (raResult != null) {
                    Log.d("SpamScraper", "Reverse Australia API checked: isSpam=${raResult.isSpam}")
                    if (raResult.isSpam) return raResult
                }
            } else {
                val raResult = scrapeReverseAustralia(cleanedNumber)
                if (raResult != null) {
                    Log.d("SpamScraper", "Reverse Australia scrape checked: isSpam=${raResult.isSpam}")
                    if (raResult.isSpam) return raResult
                }
            }
        }

        // 3. Check Unknown Phone Scraping
        if (useUnknownPhone) {
            val upResult = scrapeUnknownPhone(cleanedNumber)
            if (upResult != null) {
                Log.d("SpamScraper", "Unknown Phone scrape checked: isSpam=${upResult.isSpam}")
                if (upResult.isSpam) return upResult
            }
        }

        return SpamCheckResult(
            isSpam = false,
            carrier = "Unknown",
            lineType = "Unknown",
            comments = "Not flagged by any active API",
            source = "None",
            score = 0
        )
    }

    private fun scrapeReverseAustralia(number: String): SpamCheckResult? {
        val localNumber = formatToLocalAu(number)
        val url = "https://www.reverseaustralia.com/lookup/$localNumber/"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val html = response.body?.string() ?: return null
                val doc = Jsoup.parse(html)
                
                // Reverse Australia comments are enclosed in elements with class "comment-bit"
                val commentElements = doc.select(".comment-bit")
                var isSpam = false
                var spamReason = ""
                
                val spamKeywords = listOf(
                    "telemarketer", "spam call", "nuisance call", "scam", 
                    "debt collector", "reported as spam", "harassment", "robo"
                )
                
                for (comment in commentElements) {
                    val commentText = comment.text().lowercase()
                    val matchedKeyword = spamKeywords.find { commentText.contains(it) }
                    if (matchedKeyword != null) {
                        isSpam = true
                        spamReason = "Matched keyword '$matchedKeyword' in comments"
                        break
                    }
                }
                
                val commentsText = if (isSpam) {
                    "Flagged via ReverseAustralia: $spamReason"
                } else {
                    "ReverseAustralia: Not flagged as spam (Comments found: ${commentElements.size})"
                }

                SpamCheckResult(
                    isSpam = isSpam,
                    carrier = "Unknown",
                    lineType = "Unknown",
                    comments = commentsText,
                    source = "ReverseAustralia",
                    score = if (isSpam) 60 else 0
                )
            }
        } catch (e: Exception) {
            Log.e("SpamScraper", "Reverse Australia scrape exception: ${e.message}")
            null
        }
    }

    private fun scrapeUnknownPhone(number: String): SpamCheckResult? {
        val cleanDigits = number.replace(Regex("[^0-9]"), "")
        if (cleanDigits.isEmpty()) return null
        
        val url = "https://www.unknownphone.com/phone/$cleanDigits"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val html = response.body?.string() ?: return null
                val doc = Jsoup.parse(html)
                
                // Select elements that typically hold user reviews or reports
                val commentElements = doc.select(".comment, .review, .post, .message, .comment-bit, .comment-body, .comment-text")
                var isSpam = false
                var spamReason = ""
                
                val spamKeywords = listOf(
                    "telemarketing", "harassment", "debt collector", "scam", 
                    "spam", "danger", "hazardous", "negative"
                )
                
                for (comment in commentElements) {
                    val commentText = comment.text().lowercase()
                    val matchedKeyword = spamKeywords.find { commentText.contains(it) }
                    if (matchedKeyword != null) {
                        isSpam = true
                        spamReason = "Matched keyword '$matchedKeyword' in comments"
                        break
                    }
                }
                
                // Also check for explicit danger level ratings on the page
                val pageTextLower = doc.body().text().lowercase()
                if (!isSpam) {
                    val dangerPhrases = listOf(
                        "danger level: dangerous",
                        "danger level: harassing",
                        "danger level: suspicious",
                        "danger level: high",
                        "danger level: spam",
                        "danger level: scam"
                    )
                    val matchedDanger = dangerPhrases.find { pageTextLower.contains(it) }
                    if (matchedDanger != null) {
                        isSpam = true
                        spamReason = "Danger level flag: '$matchedDanger'"
                    }
                }
                
                val commentsText = if (isSpam) {
                    "Flagged via UnknownPhone: $spamReason"
                } else {
                    "UnknownPhone: Not flagged as spam via scraping"
                }

                SpamCheckResult(
                    isSpam = isSpam,
                    carrier = "Unknown",
                    lineType = "Unknown",
                    comments = commentsText,
                    source = "UnknownPhone",
                    score = if (isSpam) 70 else 0
                )
            }
        } catch (e: Exception) {
            Log.e("SpamScraper", "UnknownPhone scrape exception: ${e.message}")
            null
        }
    }



    private fun checkVeriphone(number: String, apiKey: String): SpamCheckResult? {
        val url = "https://api.veriphone.io/v2/verify?phone=$number&key=$apiKey"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bodyStr = response.body?.string() ?: return null
                val json = JSONObject(bodyStr)
                val isValid = json.optBoolean("phone_valid", false)
                val carrier = json.optString("carrier", "Unknown")
                val lineType = json.optString("phone_type", "Unknown")

                val isSpam = !isValid || lineType.lowercase() == "premium_rate"
                
                SpamCheckResult(
                    isSpam = isSpam,
                    carrier = carrier,
                    lineType = lineType,
                    comments = if (isSpam) "Veriphone flagged number as invalid or premium type." else "Veriphone: valid number",
                    source = "Veriphone",
                    score = if (isSpam) 80 else 0
                )
            }
        } catch (e: Exception) {
            Log.e("SpamScraper", "Veriphone exception: ${e.message}")
            null
        }
    }

    private fun checkReverseAustraliaApi(number: String, apiKey: String): SpamCheckResult? {
        val localNumber = formatToLocalAu(number)
        // Reverse Australia Spam API endpoint:
        // http://api.reverseaustralia.com/spamlookup.php?format=json&key=APIKEY&q=PHONE
        val url = "https://api.reverseaustralia.com/spamlookup.php?format=json&key=$apiKey&q=$localNumber"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bodyStr = response.body?.string() ?: return null
                val json = JSONObject(bodyStr)
                
                // Response format:
                // {"phone":"(02) 8090 5401","score":32,"lastYear":2,"last6Months":1,"total":5,"lastComplaint":1288249200}
                val score = json.optInt("score", 0)
                val total = json.optInt("total", 0)
                val last6Months = json.optInt("last6Months", 0)
                val lastYear = json.optInt("lastYear", 0)
                
                // Evaluate spam criteria (spam score >= 30, or total complaints >= 3)
                val isSpam = score >= 30 || total >= 3
                
                val comments = "Spam Score: $score/100, Total Complaints: $total (Last 6 Months: $last6Months)"
                
                SpamCheckResult(
                    isSpam = isSpam,
                    carrier = "Unknown",
                    lineType = "Unknown",
                    comments = if (isSpam) "ReverseAustralia API Flagged: $comments" else "ReverseAustralia: Low spam probability ($comments)",
                    source = "ReverseAustralia",
                    score = score
                )
            }
        } catch (e: Exception) {
            Log.e("SpamScraper", "Reverse Australia API exception: ${e.message}")
            null
        }
    }

    fun scrapeAustralianAreaCodes(): List<String> {
        // Return static Australian area codes to avoid unnecessary scraping queries
        return listOf("02 - NSW/ACT", "03 - VIC/TAS", "07 - QLD", "08 - WA/SA/NT", "04 - Mobile")
    }

    private fun formatToLocalAu(number: String): String {
        var clean = number.replace("+", "")
        if (clean.startsWith("61")) {
            clean = "0" + clean.substring(2)
        }
        return clean
    }
}
