package com.evraklens.app.ai

import android.graphics.Bitmap
import android.util.Base64
import com.evraklens.app.data.ApiProviderConfig
import com.evraklens.app.data.ApiProviderType
import com.evraklens.app.export.PdfAndTiffExporter
import com.evraklens.app.model.AiAnalysisResult
import com.evraklens.app.model.DocumentType
import com.evraklens.app.model.PartyInfo
import com.evraklens.app.model.PartyRole
import com.evraklens.app.validation.TurkishIdValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object AiVisionClient {

    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 55_000

    suspend fun testConnection(config: ApiProviderConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.baseUrl.isNotBlank()) { "Temel adres boş olamaz." }
            require(config.modelName.isNotBlank()) { "Model adı boş olamaz." }
            if (config.type != ApiProviderType.OPENAI_COMPATIBLE) {
                require(config.apiKey.isNotBlank()) { "API anahtarı girilmemiş." }
            }

            val raw = when (config.type) {
                ApiProviderType.GEMINI -> callGemini(config, "Sadece OK yaz.", emptyList())
                ApiProviderType.GROQ, ApiProviderType.OPENAI_COMPATIBLE ->
                    callOpenAiCompatible(config, "Sadece OK yaz.", emptyList(), maxTokens = 24)
            }
            "Bağlantı başarılı: ${raw.trim().take(60)}"
        }
    }

    suspend fun analyzeDocument(
        providers: List<ApiProviderConfig>,
        docType: DocumentType,
        images: List<Bitmap>
    ): Result<AiAnalysisResult> = withContext(Dispatchers.IO) {
        val active = providers.filter {
            it.enabled &&
                it.baseUrl.isNotBlank() &&
                it.modelName.isNotBlank() &&
                (it.type == ApiProviderType.OPENAI_COMPATIBLE || it.apiKey.isNotBlank())
        }

        if (active.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Ayarlarda aktif yapay zeka bağlantısı tanımlı değil.")
            )
        }
        if (images.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Analiz için en az bir görsel gerekir.")
            )
        }

        val encodedImages = images.map { encodeJpegBase64(it) }
        val prompt = buildPrompt(docType, images.size)
        val errors = mutableListOf<String>()

        for (provider in active) {
            val attempt = runCatching {
                val rawResponse = when (provider.type) {
                    ApiProviderType.GEMINI -> callGemini(provider, prompt, encodedImages)
                    ApiProviderType.GROQ, ApiProviderType.OPENAI_COMPATIBLE ->
                        callOpenAiCompatible(provider, prompt, encodedImages, maxTokens = 1800)
                }
                parseAiResult(rawResponse, provider.type.title)
            }
            if (attempt.isSuccess) {
                return@withContext attempt
            } else {
                errors.add("${provider.type.title}: ${attempt.exceptionOrNull()?.message ?: "bilinmeyen hata"}")
            }
        }

        Result.failure(IllegalStateException(errors.joinToString("\n")))
    }

    private fun buildPrompt(docType: DocumentType, imageCount: Int): String {
        val typeGuidance = when (docType) {
            DocumentType.CEK -> """
                Bu $imageCount görsel bir Türk ticari çekinin ön ve arka yüzüdür.
                - Ön yüzde keşideciyi borçlu olarak çıkar ve rolünü KESIDECI yap.
                - Lehtarı ciro silsilesi dışında aday olarak sakla.
                - Arka yüzde ciro silsilesini yukarıdan aşağı sırala. Banka kaşesi, "takas", "karşılıksızdır", "tahsil içindir", "ibraz edilmiştir", "sorumluluk tutarı" gibi banka şerhlerini kişi olarak ekleme.
                - Banka şerhleri hariç en altta yer alan gerçek kişi veya şirketi alacakli_adi alanına yaz.
                - Önceki cirantaları borclular listesine CIRANTA rolüyle ekle.
                - Arka yüzde karşılıksızdır kaşesi varsa karsiliksizdir değerini true yap; ibraz tarihini ibraz_vade_teblig_tarihi alanına yaz.
                - Takas sistemi kapsamında kısmi ödeme veya bankanın yasal sorumluluk tutarı ödemesi yazıyorsa tutarı kismi_odeme alanına yalnızca sayı olarak yaz, odeme_notu alanında kaynağını belirt. Ödeme yoksa kismi_odeme değerini 0 yap.
            """.trimIndent()
            DocumentType.BONO -> """
                Bu $imageCount görsel bir bono veya emre muharrer senedin ön ve arka yüzüdür.
                - Ön yüzde düzenleyeni DUZENLEYEN rolüyle, varsa avalist veya kefili KEFIL rolüyle borclular listesine ekle.
                - Arka yüzde ciro varsa en alttaki isim alacakli_adi olur ve önceki cirantalar CIRANTA olarak eklenir. Ciro yoksa ön yüzdeki lehtar alacakli_adi olur.
                - Vade tarihini ibraz_vade_teblig_tarihi alanına yaz. Protesto şerhi varsa protestolu değerini true yap.
                - Kısmi ödeme kaydı varsa kismi_odeme alanına yaz.
            """.trimIndent()
            DocumentType.MAHKEME -> """
                Bu $imageCount görsel bir mahkeme veya icra dairesi evrakıdır.
                - Kurum veya mahkeme adını banka_veya_mahkeme alanına yaz.
                - Esas veya dosya numarasını seri_veya_esas_no alanına yaz.
                - Belge tarihini duzenleme_tarihi alanına, tebliğ veya kritik tarihi ibraz_vade_teblig_tarihi alanına yaz.
                - Varsa alacaklı ve borçlu tarafları ilgili alanlara ekle.
            """.trimIndent()
        }

        return """
            Sen Türk hukuk ofisleri için belge inceleyen bir yapay zeka asistanısın.
            $typeGuidance

            Kesin kurallar:
            1. Belgede açıkça görünmeyen TC kimlik numarası, vergi numarası, tutar veya tarihi ASLA uydurma; boş string bırak ve belirsiz_alanlar dizisine ekle.
            2. Yanıtın yalnızca geçerli tek bir JSON nesnesi olsun; başına veya sonuna markdown açıklama yazma.
            3. Tutarlar örneğin "250000.00" biçiminde sayısal string olsun.

            JSON şeması:
            {
              "alacakli_adi": "",
              "alacakli_kimlik_no": "",
              "alacakli_kaynak": "",
              "ciro_adaylari": [
                {"ad": "", "kimlik_no": "", "kaynak": ""}
              ],
              "borclular": [
                {"rol": "KESIDECI|DUZENLEYEN|KEFIL|CIRANTA|DIGER", "ad": "", "kimlik_no": "", "kaynak": ""}
              ],
              "evrak_bedeli": "",
              "kismi_odeme": "",
              "yazili_tutar": "",
              "para_birimi": "TL",
              "duzenleme_tarihi": "",
              "ibraz_vade_teblig_tarihi": "",
              "duzenleme_yeri": "",
              "banka_veya_mahkeme": "",
              "seri_veya_esas_no": "",
              "karsiliksizdir": false,
              "takas_odemesi_var": false,
              "protestolu": false,
              "odeme_notu": "",
              "kisa_aciklama": "",
              "belirsiz_alanlar": []
            }
        """.trimIndent()
    }

    private fun callGemini(
        config: ApiProviderConfig,
        prompt: String,
        imagesBase64: List<String>
    ): String {
        val base = config.baseUrl.trim().trimEnd('/')
        val endpoint = if (base.contains("/v1beta") || base.contains("/v1/models")) {
            "$base/models/${config.modelName.trim()}:generateContent"
        } else {
            "$base/v1beta/models/${config.modelName.trim()}:generateContent"
        }

        val parts = JSONArray().apply {
            put(JSONObject().put("text", prompt))
            imagesBase64.forEach { b64 ->
                put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", b64)
                    )
                )
            }
        }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.1)
                    .apply {
                        if (imagesBase64.isNotEmpty()) {
                            put("responseMimeType", "application/json")
                        }
                    }
            )

        val headers = mapOf("x-goog-api-key" to config.apiKey.trim())
        val responseText = postJson(endpoint, body.toString(), headers)
        val root = JSONObject(responseText)
        val candidates = root.optJSONArray("candidates")
            ?: throw IllegalStateException("Gemini yanıtında sonuç dizisi bulunamadı.")
        if (candidates.length() == 0) {
            throw IllegalStateException("Gemini boş yanıt döndürdü.")
        }
        val contentParts = candidates.getJSONObject(0)
            .optJSONObject("content")
            ?.optJSONArray("parts")
            ?: throw IllegalStateException("Gemini içerik parçaları okunamadı.")

        val sb = StringBuilder()
        for (i in 0 until contentParts.length()) {
            sb.append(contentParts.getJSONObject(i).optString("text", ""))
        }
        return sb.toString()
    }

    private fun callOpenAiCompatible(
        config: ApiProviderConfig,
        prompt: String,
        imagesBase64: List<String>,
        maxTokens: Int
    ): String {
        val base = config.baseUrl.trim().trimEnd('/')
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"

        val contentValue: Any = if (imagesBase64.isEmpty()) {
            prompt
        } else {
            JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", prompt))
                imagesBase64.forEach { b64 ->
                    put(
                        JSONObject()
                            .put("type", "image_url")
                            .put(
                                "image_url",
                                JSONObject().put("url", "data:image/jpeg;base64,$b64")
                            )
                    )
                }
            }
        }

        val body = JSONObject()
            .put("model", config.modelName.trim())
            .put("temperature", 0.1)
            .put("max_tokens", maxTokens)
            .put(
                "messages",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", contentValue)
                )
            )

        val headers = mutableMapOf<String, String>()
        if (config.apiKey.isNotBlank()) {
            headers["Authorization"] = "Bearer ${config.apiKey.trim()}"
        }

        val responseText = postJson(endpoint, body.toString(), headers)
        val root = JSONObject(responseText)
        val choices = root.optJSONArray("choices")
            ?: throw IllegalStateException("API yanıtında choices alanı bulunamadı.")
        if (choices.length() == 0) {
            throw IllegalStateException("API boş yanıt döndürdü.")
        }
        val message = choices.getJSONObject(0).getJSONObject("message")
        return message.optString("content", "")
    }

    private fun postJson(endpoint: String, jsonBody: String, extraHeaders: Map<String, String>): String {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }

        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(jsonBody)
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: ${text.take(220)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun parseAiResult(rawText: String, providerLabel: String): AiAnalysisResult {
        val jsonText = extractJsonObject(rawText)
        val json = JSONObject(jsonText)

        val candidates = mutableListOf<PartyInfo>()
        val candArr = json.optJSONArray("ciro_adaylari")
        if (candArr != null) {
            for (i in 0 until candArr.length()) {
                val obj = candArr.optJSONObject(i) ?: continue
                val ad = obj.cleanString("ad")
                if (ad.isEmpty()) continue
                val idRaw = obj.cleanString("kimlik_no")
                val idCheck = TurkishIdValidator.inspectIdNumber(idRaw)
                candidates.add(
                    PartyInfo(
                        role = PartyRole.ALACAKLI,
                        name = ad,
                        idNumber = idCheck.cleaned,
                        idType = idCheck.idType,
                        idValid = idCheck.isValid,
                        sourceHint = obj.cleanString("kaynak")
                    )
                )
            }
        }

        val debtors = mutableListOf<PartyInfo>()
        val debtArr = json.optJSONArray("borclular")
        if (debtArr != null) {
            for (i in 0 until debtArr.length()) {
                val obj = debtArr.optJSONObject(i) ?: continue
                val ad = obj.cleanString("ad")
                if (ad.isEmpty()) continue
                val idRaw = obj.cleanString("kimlik_no")
                val idCheck = TurkishIdValidator.inspectIdNumber(idRaw)
                debtors.add(
                    PartyInfo(
                        role = PartyRole.fromName(obj.cleanString("rol")),
                        name = ad,
                        idNumber = idCheck.cleaned,
                        idType = idCheck.idType,
                        idValid = idCheck.isValid,
                        sourceHint = obj.cleanString("kaynak")
                    )
                )
            }
        }

        val uncertain = mutableListOf<String>()
        val uncArr = json.optJSONArray("belirsiz_alanlar")
        if (uncArr != null) {
            for (i in 0 until uncArr.length()) {
                val item = uncArr.optString(i, "").trim()
                if (item.isNotEmpty() && !item.equals("null", ignoreCase = true)) {
                    uncertain.add(item)
                }
            }
        }

        val creditorIdCheck = TurkishIdValidator.inspectIdNumber(json.cleanString("alacakli_kimlik_no"))

        return AiAnalysisResult(
            providerLabel = providerLabel,
            suggestedCreditorName = json.cleanString("alacakli_adi"),
            suggestedCreditorIdNo = creditorIdCheck.cleaned,
            creditorSourceHint = json.cleanString("alacakli_kaynak"),
            endorsementCandidates = candidates,
            debtors = debtors,
            amountKurus = TurkishIdValidator.parseAmountToKurus(json.cleanString("evrak_bedeli")),
            paidKurus = TurkishIdValidator.parseAmountToKurus(json.cleanString("kismi_odeme")),
            writtenAmountText = json.cleanString("yazili_tutar"),
            currency = json.cleanString("para_birimi").ifBlank { "TL" },
            issueDate = json.cleanString("duzenleme_tarihi"),
            dueOrIbrazDate = json.cleanString("ibraz_vade_teblig_tarihi"),
            placeOfIssue = json.cleanString("duzenleme_yeri"),
            bankOrCourtName = json.cleanString("banka_veya_mahkeme"),
            serialOrCaseNo = json.cleanString("seri_veya_esas_no"),
            hasDishonorStamp = json.optBoolean("karsiliksizdir", false),
            hasTakasPayment = json.optBoolean("takas_odemesi_var", false),
            hasProtest = json.optBoolean("protestolu", false),
            paymentNote = json.cleanString("odeme_notu"),
            aiSummaryNote = json.cleanString("kisa_aciklama"),
            uncertainFields = uncertain
        )
    }

    private fun extractJsonObject(raw: String): String {
        val cleaned = raw
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return cleaned.substring(start, end + 1)
        }
        throw IllegalStateException("Yapay zeka yanıtından geçerli JSON çıkarılamadı.")
    }

    private fun JSONObject.cleanString(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val value = optString(key, "").trim()
        return if (value.equals("null", ignoreCase = true)) "" else value
    }

    private fun encodeJpegBase64(bitmap: Bitmap): String {
        val scaled = if (maxOf(bitmap.width, bitmap.height) > 1600) {
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            PdfAndTiffExporter.scaleDownIfNeeded(copy, 1600)
        } else {
            bitmap
        }
        return try {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}
