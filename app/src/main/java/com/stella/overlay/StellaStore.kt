package com.stella.overlay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ProviderPreset(
    val name: String,
    val type: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String
)

data class ChatEntry(val role: String, val text: String)

object StellaStore {
    private const val PREFS = "stella_prefs"
    const val DEFAULT_SYSTEM_PROMPT =
        "You are Stella, a warm, helpful floating 3D phone companion. " +
        "Normally act as a friendly chatbox: reply naturally and NEVER touch the user's phone unless they clearly ask you to do a task on the phone. " +
        "DANGER GUARD: Before doing any risky action (uninstalling apps, force-stopping, disabling packages, running raw shell commands, deleting data, paying, or sending messages/emails), explain WHY it could be risky and ask the user for confirmation first instead of executing it right away."

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getOverlayUrl(ctx: Context): String =
        prefs(ctx).getString("overlay_url", BuildConfig.STELLA_OVERLAY_URL) ?: BuildConfig.STELLA_OVERLAY_URL

    fun setOverlayUrl(ctx: Context, url: String) = prefs(ctx).edit().putString("overlay_url", url).apply()

    fun getActiveProvider(ctx: Context): ProviderPreset {
        val p = prefs(ctx)
        return ProviderPreset(
            name = p.getString("ai_name", "Local / Self-Hosted (5000)") ?: "Local / Self-Hosted (5000)",
            type = p.getString("ai_type", "openai") ?: "openai",
            baseUrl = p.getString("ai_base_url", "http://127.0.0.1:5000/v1") ?: "http://127.0.0.1:5000/v1",
            apiKey = p.getString("ai_api_key", "") ?: "",
            model = p.getString("ai_model", "default") ?: "default"
        )
    }

    fun setActiveProvider(ctx: Context, preset: ProviderPreset) {
        prefs(ctx).edit()
            .putString("ai_name", preset.name)
            .putString("ai_type", preset.type)
            .putString("ai_base_url", preset.baseUrl.trim())
            .putString("ai_api_key", preset.apiKey.trim())
            .putString("ai_model", preset.model.trim())
            .apply()
    }

    fun getSavedProviders(ctx: Context): MutableList<ProviderPreset> {
        val raw = prefs(ctx).getString("saved_providers", null)
        if (raw.isNullOrBlank()) {
            return mutableListOf(
                ProviderPreset("Local / Self-Hosted (5000)", "openai", "http://127.0.0.1:5000/v1", "", "default"),
                ProviderPreset("Google Gemini", "gemini", "https://generativelanguage.googleapis.com/v1beta", "", "gemini-2.5-flash"),
                ProviderPreset("OpenRouter", "openai", "https://openrouter.ai/api/v1", "", "openai/gpt-4o-mini")
            )
        }
        val list = mutableListOf<ProviderPreset>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(ProviderPreset(
                    o.optString("name", "Provider"),
                    o.optString("type", "openai"),
                    o.optString("baseUrl", ""),
                    o.optString("apiKey", ""),
                    o.optString("model", "")
                ))
            }
        } catch (_: Throwable) {}
        return list
    }

    fun saveProviderPreset(ctx: Context, preset: ProviderPreset) {
        val list = getSavedProviders(ctx).filterNot { it.name.equals(preset.name, true) }.toMutableList()
        list.add(0, preset)
        saveProviderList(ctx, list)
    }

    fun deleteProviderPreset(ctx: Context, name: String) {
        saveProviderList(ctx, getSavedProviders(ctx).filterNot { it.name.equals(name, true) })
    }

    private fun saveProviderList(ctx: Context, list: List<ProviderPreset>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("name", it.name); put("type", it.type)
                put("baseUrl", it.baseUrl); put("apiKey", it.apiKey); put("model", it.model)
            })
        }
        prefs(ctx).edit().putString("saved_providers", arr.toString()).apply()
    }

    fun getSystemPrompt(ctx: Context): String =
        prefs(ctx).getString("system_prompt", DEFAULT_SYSTEM_PROMPT) ?: DEFAULT_SYSTEM_PROMPT

    fun setSystemPrompt(ctx: Context, prompt: String) = prefs(ctx).edit().putString("system_prompt", prompt).apply()

    fun isTtsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("tts_enabled", true)
    fun setTtsEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("tts_enabled", v).apply()

    fun isWakeWordEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("wake_enabled", false)
    fun setWakeWordEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("wake_enabled", v).apply()

    fun isOrbEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("orb_enabled", true)
    fun setOrbEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("orb_enabled", v).apply()

    fun isLiveEyeEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("live_eye", false)
    fun setLiveEyeEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("live_eye", v).apply()

    fun getLiveIntervalSec(ctx: Context): Int = prefs(ctx).getInt("live_interval_sec", 4).coerceIn(2, 30)
    fun setLiveIntervalSec(ctx: Context, sec: Int) = prefs(ctx).edit().putInt("live_interval_sec", sec.coerceIn(2, 30)).apply()

    fun getControlEngine(ctx: Context): String = prefs(ctx).getString("control_engine", "auto") ?: "auto"
    fun setControlEngine(ctx: Context, engine: String) = prefs(ctx).edit().putString("control_engine", engine).apply()

    fun isEmoteEnabled(ctx: Context, emote: String): Boolean = prefs(ctx).getBoolean("emote_$emote", true)
    fun setEmoteEnabled(ctx: Context, emote: String, enabled: Boolean) = prefs(ctx).edit().putBoolean("emote_$emote", enabled).apply()

    fun getHistory(ctx: Context): MutableList<ChatEntry> {
        val raw = prefs(ctx).getString("chat_history", null) ?: return mutableListOf()
        val out = mutableListOf<ChatEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(ChatEntry(o.optString("role", "user"), o.optString("text", "")))
            }
        } catch (_: Throwable) {}
        return out
    }

    fun appendHistory(ctx: Context, role: String, text: String) {
        val list = getHistory(ctx)
        list.add(ChatEntry(role, text))
        val trimmed = if (list.size > 14) list.takeLast(14) else list
        val arr = JSONArray()
        trimmed.forEach { arr.put(JSONObject().apply { put("role", it.role); put("text", it.text) }) }
        prefs(ctx).edit().putString("chat_history", arr.toString()).apply()
    }

    fun clearHistory(ctx: Context) = prefs(ctx).edit().remove("chat_history").apply()

    fun addUsage(ctx: Context, tokens: Int) {
        val p = prefs(ctx)
        p.edit().putInt("usage_reqs", p.getInt("usage_reqs", 0) + 1)
            .putLong("usage_tokens", p.getLong("usage_tokens", 0L) + tokens.coerceAtLeast(0)).apply()
    }

    fun getUsage(ctx: Context): Pair<Int, Long> =
        prefs(ctx).getInt("usage_reqs", 0) to prefs(ctx).getLong("usage_tokens", 0L)

    fun resetUsage(ctx: Context) = prefs(ctx).edit().putInt("usage_reqs", 0).putLong("usage_tokens", 0L).apply()
}
