package com.mochyy.mochymusic.api

// the translation services to pick from; every AI one speaks the openai chat format, so one client serves them all with its own address and model
data class TranslationProvider(
    /** what's saved in AiProviderKey, kept the same as the old values ("OpenRouter", "DeepL", "Mistral", "Custom") */
    val id: String,
    val label: String,
    /** chat completions address, blank for Google, DeepL and Custom (Custom uses the address typed in) */
    val chatUrl: String = "",
    val defaultModel: String = "",
    val needsKey: Boolean = true,
    /** where to get a key, shown under the key field */
    val keyPage: String? = null,
    /** an AI model, so the translate / pronunciation / romanise modes and extra wishes apply */
    val isAi: Boolean = true,
)

object TranslationProviders {
    val all = listOf(
        TranslationProvider("Google", "Google Translate", needsKey = false, isAi = false),
        TranslationProvider("DeepL", "DeepL", keyPage = "https://www.deepl.com/your-account/keys", isAi = false),
        TranslationProvider("OpenRouter", "OpenRouter", "https://openrouter.ai/api/v1/chat/completions", "openrouter/auto", keyPage = "https://openrouter.ai/keys"),
        TranslationProvider("OpenAI", "OpenAI", "https://api.openai.com/v1/chat/completions", "gpt-4o-mini", keyPage = "https://platform.openai.com/api-keys"),
        TranslationProvider("Gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "gemini-2.5-flash", keyPage = "https://aistudio.google.com/apikey"),
        TranslationProvider("Claude", "Anthropic Claude", "https://api.anthropic.com/v1/chat/completions", "claude-haiku-5-5", keyPage = "https://console.anthropic.com/settings/keys"),
        TranslationProvider("Groq", "Groq", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile", keyPage = "https://console.groq.com/keys"),
        TranslationProvider("DeepSeek", "DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-chat", keyPage = "https://platform.deepseek.com/api_keys"),
        TranslationProvider("Mistral", "Mistral", "https://api.mistral.ai/v1/chat/completions", "mistral-small-latest", keyPage = "https://console.mistral.ai/api-keys"),
        TranslationProvider("Ollama", "Ollama", "http://localhost:11434/v1/chat/completions", "llama3.2", needsKey = false),
        TranslationProvider("Custom", "Custom", needsKey = false),
    )

    // an unknown saved value falls back to OpenRouter, which is what the app used before this list existed
    fun of(id: String): TranslationProvider = all.firstOrNull { it.id == id } ?: all.first { it.id == "OpenRouter" }

    fun hasKeyFor(provider: String, aiKey: String, deeplKey: String): Boolean {
        val p = of(provider)
        return when {
            p.id == "Google" -> false
            p.id == "DeepL" -> deeplKey.isNotBlank()
            !p.needsKey -> true
            else -> aiKey.isNotBlank()
        }
    }

    // the address a request goes to: a preset's own one, or the typed one for Custom (and Ollama when changed)
    fun chatUrl(provider: String, typedUrl: String): String {
        val p = of(provider)
        val typed = typedUrl.trim()
        val custom = typed.isNotBlank() && typed != "https://openrouter.ai/api/v1"
        return when {
            p.id == "Custom" || (p.id == "Ollama" && custom) -> typed.let { if (it.endsWith("/chat/completions")) it else it.trimEnd('/') + "/chat/completions" }
            else -> p.chatUrl
        }
    }

    private val PrivateIpv4 = Regex("^(?:10\\.\\d{1,3}|192\\.168|172\\.(?:1[6-9]|2\\d|3[01]))\\.\\d{1,3}\\.\\d{1,3}$")

    // plain http only on this phone or the home network, for a model running on your own computer; anything else must be https
    fun allowsUrl(url: okhttp3.HttpUrl): Boolean {
        if (url.isHttps) return true
        val host = url.host
        return host == "localhost" || host == "127.0.0.1" || host == "::1" || host.endsWith(".local") ||
            PrivateIpv4.matches(host)
    }
}
