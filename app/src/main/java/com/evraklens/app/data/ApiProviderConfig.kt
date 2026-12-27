package com.evraklens.app.data

enum class ApiProviderType(
    val title: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val helperNote: String
) {
    GEMINI(
        title = "Google Gemini API",
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        defaultModel = "",
        helperNote = "Çek ve bono ön-arka fotoğraf analizi için aktif görsel model adını girin."
    ),
    GROQ(
        title = "Groq API",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "",
        helperNote = "Hızlı metin ayrıştırma veya aktif görsel modelle çözümleme için model adını girin."
    ),
    OPENAI_COMPATIBLE(
        title = "Özel OpenAI Uyumlu Sunucu",
        defaultBaseUrl = "",
        defaultModel = "",
        helperNote = "OpenRouter, farklı servisler veya ileride kurulacak yerel bilgisayar sunucusu için."
    )
}

data class ApiProviderConfig(
    val type: ApiProviderType,
    val enabled: Boolean = false,
    val baseUrl: String = type.defaultBaseUrl,
    val modelName: String = type.defaultModel,
    val apiKey: String = ""
)
