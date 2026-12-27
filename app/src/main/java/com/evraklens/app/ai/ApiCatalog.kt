package com.evraklens.app.ai

import com.evraklens.app.data.ApiProviderConfig
import com.evraklens.app.data.ApiProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

enum class ProviderKind {
    GEMINI,
    GROQ,
    OPENAI_COMPATIBLE
}

data class ModelOption(
    val id: String,
    val displayName: String,
    val note: String = "",
    val badge: String = "",
    val isLive: Boolean = false
)

data class FetchedModelList(
    val items: List<ModelOption>
)

data class ServerPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val keyPageUrl: String,
    val keyButtonLabel: String,
    val note: String,
    val guideSteps: List<String>,
    val models: List<ModelOption>,
    val isCustom: Boolean = false
)

data class ProviderGuide(
    val keyPageUrl: String,
    val keyButtonLabel: String,
    val summary: String,
    val steps: List<String>,
    val privacyNote: String
)

object ApiCatalog {

    const val GEMINI_KEY_URL = "https://aistudio.google.com/apikey"
    const val GROQ_KEY_URL = "https://console.groq.com/keys"
    const val OPENROUTER_KEY_URL = "https://openrouter.ai/keys"
    const val OPENAI_KEY_URL = "https://platform.openai.com/api-keys"

    val geminiModels: List<ModelOption> = listOf(
        ModelOption(
            id = "gemini-3.8-flash",
            displayName = "Gemini 3.8 Flash",
            note = "Görsel, PDF ve Türkçe evrak çözümlemede hızlı ve dengeli seçim.",
            badge = "Önerilen · Ücretsiz katman"
        ),
        ModelOption(
            id = "gemini-3.5-flash-lite",
            displayName = "Gemini 3.5 Flash-Lite",
            note = "Çok hızlı çalışır, temel alan ayıklama için idealdir.",
            badge = "Ücretsiz katman"
        ),
        ModelOption(
            id = "gemini-helium",
            displayName = "Gemini Helium",
            note = "Yeni Gemini 4 serisi, karmaşık çek ve ciro okumada güçlüdür.",
            badge = "Gemini 4 · Ücretsiz katman"
        ),
        ModelOption(
            id = "gemini-4-neon",
            displayName = "Gemini 4 Neon",
            note = "Yüksek doğruluk odaklı model, hesabın ücretli katmanına bağlı olabilir.",
            badge = "Gelişmiş"
        ),
        ModelOption(
            id = "gemini-3.1-flash-lite",
            displayName = "Gemini 3.1 Flash-Lite",
            note = "Hafif ve düşük gecikmeli yedek seçenek.",
            badge = "Hafif"
        )
    )

    val groqModels: List<ModelOption> = listOf(
        ModelOption(
            id = "qwen/qwen3.8-27b",
            displayName = "Qwen 3.8 27B",
            note = "Groq üzerindeki güncel görsel ve OCR destekli çok modlu model.",
            badge = "Önerilen · Görsel ve OCR"
        )
    )

    val serverPresets: List<ServerPreset> = listOf(
        ServerPreset(
            id = "openrouter",
            label = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            keyPageUrl = OPENROUTER_KEY_URL,
            keyButtonLabel = "OpenRouter Anahtarı Al",
            note = "Tek anahtarla ücretsiz ve ücretli birçok görsel modele erişim.",
            guideSteps = listOf(
                "Aşağıdaki OpenRouter bağlantısını açıp ücretsiz hesap oluştur.",
                "API Keys ekranından yeni bir anahtar üret ve hemen kopyala.",
                "Anahtar sk-or- ile başlar; buraya yapıştırıp ücretsiz modeli seç."
            ),
            models = listOf(
                ModelOption(
                    id = "nvidia/nemotron-3.5-super-vl:free",
                    displayName = "Nemotron 3.5 Super VL",
                    note = "OpenRouter üzerinde ücretsiz görsel ve belge okuma modeli.",
                    badge = "Ücretsiz"
                ),
                ModelOption(
                    id = "openrouter/free",
                    displayName = "OpenRouter Free Router",
                    note = "Müsait ücretsiz modele otomatik yönlendirir; görsel desteği değişebilir.",
                    badge = "Ücretsiz yönlendirici"
                ),
                ModelOption(
                    id = "openai/gpt-6-luna",
                    displayName = "GPT-6 Luna OpenRouter",
                    note = "Ekonomik ve hızlı ücretli görsel model.",
                    badge = "Ücretli"
                )
            )
        ),
        ServerPreset(
            id = "openai",
            label = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            keyPageUrl = OPENAI_KEY_URL,
            keyButtonLabel = "OpenAI Anahtarı Al",
            note = "Doğrudan OpenAI API bağlantısı; ön ödemeli bakiye gerekir.",
            guideSteps = listOf(
                "OpenAI Platform bağlantısını açıp oturum aç ve Billing bölümünden bakiye yükle.",
                "API Keys ekranında Create new secret key seçeneğine dokun.",
                "sk- ile başlayan anahtar yalnızca bir kez gösterilir; hemen kopyalayıp yapıştır."
            ),
            models = listOf(
                ModelOption(
                    id = "gpt-6-luna",
                    displayName = "GPT-6 Luna",
                    note = "Belge ayıklama ve özetleme için en ekonomik GPT-6 modeli.",
                    badge = "Önerilen · Ekonomik"
                ),
                ModelOption(
                    id = "gpt-6-sol",
                    displayName = "GPT-6 Sol",
                    note = "Karmaşık el yazısı ve ciro zincirleri için dengeli GPT-6 modeli.",
                    badge = "Gelişmiş"
                )
            )
        ),
        ServerPreset(
            id = "groq_compat",
            label = "Groq Yedek Uç Nokta",
            baseUrl = "https://api.groq.com/openai/v1",
            keyPageUrl = GROQ_KEY_URL,
            keyButtonLabel = "Groq Anahtarı Al",
            note = "İkinci bir Groq anahtarı veya yedek model denemek için kullanılabilir.",
            guideSteps = listOf(
                "GroqCloud bağlantısını açıp ücretsiz hesapla giriş yap.",
                "API Keys sayfasından Create API Key ile gsk_ anahtarını üret.",
                "Anahtarı buraya yapıştırıp Qwen 3.8 27B modelini seç."
            ),
            models = groqModels
        ),
        ServerPreset(
            id = "custom",
            label = "Özel veya Yerel Sunucu",
            baseUrl = "",
            keyPageUrl = OPENROUTER_KEY_URL,
            keyButtonLabel = "OpenRouter Anahtarı Al",
            note = "Kendi sunucun, Ollama veya LM Studio benzeri OpenAI uyumlu adresler için.",
            guideSteps = listOf(
                "Elle düzenle seçeneğini açıp sunucu temel adresini gir.",
                "Yerel sunucularda API anahtarı boş bırakılabilir.",
                "Modelleri Getir düğmesiyle sunucudaki kurulu modelleri çekip seçebilirsin."
            ),
            models = emptyList(),
            isCustom = true
        )
    )

    private val deprecatedModelTokens = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-pro",
        "gemini-2.0-flash",
        "gemini-1.5-flash",
        "gemini-1.5-pro",
        "llama-4-scout",
        "llama-4-maverick",
        "qwen3.6-27b",
        "llama-3.2-11b-vision-preview",
        "llama-3.3-70b-versatile",
        "llama-3.1-8b-instant",
        "groq/compound"
    )

    fun kindOf(type: ApiProviderType): ProviderKind {
        val token = "${type.name} ${type.title} ${type.defaultBaseUrl}".lowercase(Locale.ROOT)
        return when {
            "gemini" in token || "generativelanguage" in token -> ProviderKind.GEMINI
            "groq" in token -> ProviderKind.GROQ
            else -> ProviderKind.OPENAI_COMPATIBLE
        }
    }

    fun matchServerPreset(baseUrl: String): ServerPreset {
        val normalized = baseUrl.trim().trimEnd('/').lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return serverPresets.first()
        return serverPresets.firstOrNull { preset ->
            !preset.isCustom && normalized.startsWith(preset.baseUrl.lowercase(Locale.ROOT))
        } ?: serverPresets.first { it.isCustom }
    }

    fun presetModelsFor(config: ApiProviderConfig): List<ModelOption> {
        return when (kindOf(config.type)) {
            ProviderKind.GEMINI -> geminiModels
            ProviderKind.GROQ -> groqModels
            ProviderKind.OPENAI_COMPATIBLE -> matchServerPreset(config.baseUrl).models
        }
    }

    fun recommendedModelId(config: ApiProviderConfig): String {
        val presets = presetModelsFor(config)
        return presets.firstOrNull()?.id ?: config.type.defaultModel
    }

    fun isDeprecatedModel(modelId: String): Boolean {
        val cleaned = modelId.trim().lowercase(Locale.ROOT)
        if (cleaned.isEmpty()) return false
        return deprecatedModelTokens.any { token -> cleaned.contains(token) }
    }

    fun guideFor(config: ApiProviderConfig): ProviderGuide {
        return when (kindOf(config.type)) {
            ProviderKind.GEMINI -> ProviderGuide(
                keyPageUrl = GEMINI_KEY_URL,
                keyButtonLabel = "Google AI Studio'dan Anahtar Al",
                summary = "Ücretsiz katman mevcuttur; kredi kartı olmadan başlayabilirsin.",
                steps = listOf(
                    "Aşağıdaki düğmeyle Google AI Studio sayfasını açıp Google hesabınla giriş yap.",
                    "Kullanım şartlarını onayla ve Create API key düğmesiyle yeni bir anahtar oluştur.",
                    "Oluşturulan anahtarı kopyalayıp yukarıdaki kutuya yapıştır. Eski kısıtsız standart anahtarlar 2026 itibarıyla reddedilebilir; yeni anahtar üretmen en sorunsuz yoldur.",
                    "Modelleri Getir veya Model Seç alanından Gemini 3.8 Flash seçip Bağlantıyı Test Et."
                ),
                privacyNote = "Ücretsiz katmandaki istekler ürün geliştirmede kullanılabilir; çok hassas müvekkil evraklarında ücretli katmanı veya yapay zekasız taramayı tercih et."
            )

            ProviderKind.GROQ -> ProviderGuide(
                keyPageUrl = GROQ_KEY_URL,
                keyButtonLabel = "GroqCloud'dan Anahtar Al",
                summary = "Kredi kartı gerekmeden ücretsiz hesap açıp hızlı API anahtarı alabilirsin.",
                steps = listOf(
                    "Aşağıdaki düğmeyle GroqCloud konsolunu açıp ücretsiz hesap oluştur.",
                    "API Keys ekranında Create API Key düğmesine basıp anlaşılır bir isim ver.",
                    "Anahtar gsk_ ile başlar ve yalnızca bir kez gösterilir; hemen kopyalayıp yukarıdaki kutuya yapıştır.",
                    "Görsel okuma için Qwen 3.8 27B seç ve Bağlantıyı Test Et."
                ),
                privacyNote = "Ücretsiz planda model başına dakikalık ve günlük kullanım limiti bulunur."
            )

            ProviderKind.OPENAI_COMPATIBLE -> {
                val preset = matchServerPreset(config.baseUrl)
                ProviderGuide(
                    keyPageUrl = preset.keyPageUrl,
                    keyButtonLabel = preset.keyButtonLabel,
                    summary = preset.note,
                    steps = preset.guideSteps,
                    privacyNote = "Özel sunucularda yalnızca güvendiğin HTTPS adreslerini kullan."
                )
            }
        }
    }

    fun formatModelDisplay(config: ApiProviderConfig, liveList: List<ModelOption>): ModelOption {
        val currentId = config.modelName.trim()
        if (currentId.isEmpty()) {
            return ModelOption(
                id = "",
                displayName = "Model seçilmedi",
                note = "Dokunarak hazır listeden bir model seç."
            )
        }
        val fromPreset = presetModelsFor(config).firstOrNull { it.id.equals(currentId, ignoreCase = true) }
        if (fromPreset != null) return fromPreset
        val fromLive = liveList.firstOrNull { it.id.equals(currentId, ignoreCase = true) }
        if (fromLive != null) return fromLive
        return ModelOption(
            id = currentId,
            displayName = currentId,
            note = if (isDeprecatedModel(currentId)) {
                "Bu model eski veya kullanım dışı olabilir; güncel öneriye geçebilirsin."
            } else {
                "Özel veya hesaptan seçilmiş model."
            }
        )
    }

    suspend fun fetchAvailableModels(config: ApiProviderConfig): Result<FetchedModelList> {
        return withContext(Dispatchers.IO) {
            runCatching {
                val kind = kindOf(config.type)
                val trimmedKey = config.apiKey.trim()
                if (kind != ProviderKind.OPENAI_COMPATIBLE && trimmedKey.isEmpty()) {
                    throw IllegalStateException("Önce bu sağlayıcı için API anahtarını yapıştır.")
                }

                val targetUrl = when (kind) {
                    ProviderKind.GEMINI -> buildGeminiModelsUrl(config.baseUrl)
                    ProviderKind.GROQ,
                    ProviderKind.OPENAI_COMPATIBLE -> buildOpenAiModelsUrl(config.baseUrl)
                }

                if (!targetUrl.startsWith("http://") && !targetUrl.startsWith("https://")) {
                    throw IllegalStateException("Sunucu adresi geçersiz. Önce listeden bir sunucu seç.")
                }

                val connection = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("Accept", "application/json")
                    if (kind == ProviderKind.GEMINI) {
                        setRequestProperty("x-goog-api-key", trimmedKey)
                    } else if (trimmedKey.isNotEmpty()) {
                        setRequestProperty("Authorization", "Bearer $trimmedKey")
                    }
                }

                try {
                    val code = connection.responseCode
                    val stream = if (code in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }
                    val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

                    if (code !in 200..299) {
                        throw IllegalStateException(formatHttpError(code, body))
                    }

                    val parsed = when (kind) {
                        ProviderKind.GEMINI -> parseGeminiModels(body)
                        ProviderKind.GROQ,
                        ProviderKind.OPENAI_COMPATIBLE -> parseOpenAiModels(body, kind)
                    }

                    if (parsed.isEmpty()) {
                        throw IllegalStateException("Hesapta kullanılabilir model bulunamadı.")
                    }

                    FetchedModelList(parsed)
                } finally {
                    connection.disconnect()
                }
            }
        }
    }

    private fun buildGeminiModelsUrl(rawBaseUrl: String): String {
        val trimmed = rawBaseUrl.trim().trimEnd('/')
        val base = when {
            trimmed.isEmpty() -> "https://generativelanguage.googleapis.com/v1beta/models"
            trimmed.endsWith("/models") -> trimmed
            trimmed.endsWith("/v1beta") || trimmed.endsWith("/v1") -> "$trimmed/models"
            "/v1beta/" in trimmed -> trimmed.substringBefore("/v1beta/") + "/v1beta/models"
            "/v1/" in trimmed -> trimmed.substringBefore("/v1/") + "/v1/models"
            else -> "$trimmed/v1beta/models"
        }
        return if ('?' in base) base else "$base?pageSize=100"
    }

    private fun buildOpenAiModelsUrl(rawBaseUrl: String): String {
        var trimmed = rawBaseUrl.trim().trimEnd('/')
        if (trimmed.endsWith("/chat/completions")) {
            trimmed = trimmed.removeSuffix("/chat/completions").trimEnd('/')
        }
        return when {
            trimmed.isEmpty() -> ""
            trimmed.endsWith("/models") -> trimmed
            else -> "$trimmed/models"
        }
    }

    private fun parseGeminiModels(jsonText: String): List<ModelOption> {
        val root = JSONObject(jsonText)
        val array = root.optJSONArray("models") ?: return emptyList()
        val allSupported = mutableListOf<ModelOption>()
        val filtered = mutableListOf<ModelOption>()
        val excludeTokens = listOf(
            "embedding", "aqa", "tts", "transcribe", "live", "audio",
            "imagen", "veo", "lyria", "nano-banana", "robotics", "computer-use"
        )
        val preferredOrder = geminiModels.map { it.id }

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val methods: JSONArray? = obj.optJSONArray("supportedGenerationMethods")
            if (methods != null && !containsString(methods, "generateContent")) {
                continue
            }
            val rawName = obj.optString("name").trim()
            val id = rawName.removePrefix("models/").trim()
            if (id.isEmpty()) continue
            val display = obj.optString("displayName").trim().ifEmpty { id }
            val desc = obj.optString("description").trim().replace("\n", " ").take(95)
            val badge = when {
                id in preferredOrder -> "Önerilen listede"
                else -> "Hesaptan geldi"
            }
            val option = ModelOption(
                id = id,
                displayName = display,
                note = desc.ifEmpty { "Hesabında aktif Gemini modeli." },
                badge = badge,
                isLive = true
            )
            allSupported.add(option)
            val lower = id.lowercase(Locale.ROOT)
            if (excludeTokens.none { it in lower }) {
                filtered.add(option)
            }
        }

        val result = if (filtered.isNotEmpty()) filtered else allSupported
        return result.distinctBy { it.id }.sortedWith(
            compareBy<ModelOption> {
                val idx = preferredOrder.indexOf(it.id)
                if (idx == -1) 999 else idx
            }.thenByDescending { it.id }
        )
    }

    private fun parseOpenAiModels(jsonText: String, kind: ProviderKind): List<ModelOption> {
        val root = JSONObject(jsonText)
        val array = root.optJSONArray("data") ?: return emptyList()
        val allModels = mutableListOf<ModelOption>()
        val filtered = mutableListOf<ModelOption>()
        val groqExclude = listOf("whisper", "orpheus", "tts", "guard", "safeguard", "compound")
        val preferredIds = if (kind == ProviderKind.GROQ) {
            groqModels.map { it.id }
        } else {
            serverPresets.flatMap { it.models }.map { it.id }
        }

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            if (id.isEmpty()) continue
            val name = obj.optString("name").trim().ifEmpty { id }
            val badge = if (id in preferredIds) "Önerilen listede" else "Hesaptan geldi"
            val option = ModelOption(
                id = id,
                displayName = name,
                note = "Sunucudan anlık olarak alındı.",
                badge = badge,
                isLive = true
            )
            allModels.add(option)
            val lower = id.lowercase(Locale.ROOT)
            if (kind != ProviderKind.GROQ || groqExclude.none { it in lower }) {
                filtered.add(option)
            }
        }

        val result = if (filtered.isNotEmpty()) filtered else allModels
        return result.distinctBy { it.id }.sortedWith(
            compareBy<ModelOption> {
                val idx = preferredIds.indexOf(it.id)
                if (idx == -1) 999 else idx
            }.thenBy { it.id.lowercase(Locale.ROOT) }
        )
    }

    private fun containsString(array: JSONArray, target: String): Boolean {
        for (i in 0 until array.length()) {
            if (array.optString(i) == target) return true
        }
        return false
    }

    private fun formatHttpError(code: Int, body: String): String {
        val apiMsg = runCatching {
            val obj = JSONObject(body)
            val errObj = obj.optJSONObject("error")
            errObj?.optString("message").orEmpty().ifBlank { obj.optString("message") }
        }.getOrDefault("").trim().take(120)

        val baseMsg = when (code) {
            400 -> "İstek reddedildi. Sunucu adresini veya anahtar kısıtlamasını kontrol et."
            401 -> "API anahtarı geçersiz veya eksik görünüyor."
            403 -> "Erişim reddedildi. Anahtar yetkisini veya bölge ayarlarını kontrol et."
            404 -> "Model listeleme adresi bulunamadı. Sunucu adresini kontrol et."
            429 -> "İstek limiti aşıldı. Biraz bekleyip tekrar dene."
            in 500..599 -> "Sağlayıcı sunucusunda geçici bir hata oluştu."
            else -> "Modeller alınamadı. Hata kodu: $code"
        }
        return if (apiMsg.isNotEmpty()) "$baseMsg $apiMsg" else baseMsg
    }
}
