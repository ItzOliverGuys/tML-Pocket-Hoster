package com.tml.pockethoster

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.io.File
import java.util.Locale

/**
 * Reads string resources from code that has no [Context] of its own (pure models such as install
 * notifications, readiness checks and the Linux self-test), so their user-visible text stays in
 * `res/values` and can be translated.
 *
 * [PocketHosterApplication] installs the app context at startup. JVM unit tests have no Android
 * resources, so until a context is installed the English values are read straight from the one
 * shared strings file (sharedUi/src/commonMain/composeResources/values/strings.xml) instead.
 */
object AppStrings {
    @Volatile
    private var context: Context? = null

    fun install(context: Context) {
        this.context = context.applicationContext ?: context
    }

    /** Reads from [context] as is (a language-wrapped context after Settings → Language changes). */
    fun installLocalized(context: Context) {
        this.context = context
    }

    fun get(@StringRes id: Int, vararg args: Any?): String {
        val ctx = context
        if (ctx != null) return ctx.getString(id, *args)
        return SourceValues.format(id, args)
    }

    /** Quantity string; JVM tests fall back to the English `one` / `other` forms. */
    fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any?): String {
        val ctx = context
        if (ctx != null) return ctx.resources.getQuantityString(id, quantity, *args)
        return SourceValues.formatPlural(id, quantity, args)
    }

    /** English values from the module's resource sources, for JVM unit tests only. */
    private object SourceValues {
        private val byName: Map<String, String> by lazy { load() }
        private val idToName: Map<Int, String> by lazy {
            R.string::class.java.fields.associate { it.getInt(null) to it.name }
        }

        private val pluralsByName: Map<String, Map<String, String>> by lazy { loadPlurals() }
        private val pluralIdToName: Map<Int, String> by lazy {
            R.plurals::class.java.fields.associate { it.getInt(null) to it.name }
        }

        fun formatPlural(id: Int, quantity: Int, args: Array<out Any?>): String {
            val name = pluralIdToName[id] ?: error("Unknown plurals resource id $id")
            val forms = pluralsByName[name] ?: error("No source value for plurals resource $name")
            val raw = (if (quantity == 1) forms["one"] else null) ?: forms["other"] ?: forms.values.first()
            return if (args.isEmpty()) raw.replace("%%", "%") else String.format(Locale.US, raw, *args)
        }

        private fun loadPlurals(): Map<String, Map<String, String>> {
            val dir = valuesDir() ?: return emptyMap()
            val block = Regex("""<plurals name="([^"]+)"[^>]*>(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL)
            val item = Regex("""<item quantity="([^"]+)"[^>]*>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
            val out = HashMap<String, Map<String, String>>()
            dir.listFiles { f -> f.name.endsWith(".xml") }?.forEach { file ->
                block.findAll(file.readText(Charsets.UTF_8)).forEach { m ->
                    out[m.groupValues[1]] = item.findAll(m.groupValues[2]).associate { it.groupValues[1] to unescape(it.groupValues[2]) }
                }
            }
            return out
        }

        // The app's strings are generated from sharedUi's strings.xml at build time (see
        // app/build.gradle.kts); tests run from app/ or from the repository root.
        private fun valuesDir(): File? = listOf(
            "../sharedUi/src/commonMain/composeResources/values",
            "sharedUi/src/commonMain/composeResources/values",
        )
            .map(::File)
            .firstOrNull { it.isDirectory }

        fun format(id: Int, args: Array<out Any?>): String {
            val name = idToName[id] ?: error("Unknown string resource id $id")
            val raw = byName[name] ?: error("No source value for string resource $name")
            return if (args.isEmpty()) raw.replace("%%", "%") else String.format(Locale.US, raw, *args)
        }

        private fun load(): Map<String, String> {
            val dir = valuesDir() ?: return emptyMap()
            val entry = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            val out = HashMap<String, String>()
            dir.listFiles { f -> f.name.endsWith(".xml") }?.forEach { file ->
                entry.findAll(file.readText(Charsets.UTF_8)).forEach { m ->
                    out[m.groupValues[1]] = unescape(m.groupValues[2])
                }
            }
            return out
        }

        // Compose resource syntax: text as written (' and " are literal), \n, \t, \uXXXX escapes.
        private fun unescape(value: String): String {
            val text = value
            val sb = StringBuilder()
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\\' && i + 1 < text.length) {
                    val n = text[i + 1]
                    val hex = if (n == 'u' && i + 6 <= text.length) text.substring(i + 2, i + 6).toIntOrNull(16) else null
                    when {
                        hex != null -> { sb.append(hex.toChar()); i += 6; continue }
                        n == 'n' -> sb.append('\n')
                        n == 't' -> sb.append('\t')
                        else -> sb.append(n)
                    }
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&amp;", "&")
        }
    }
}
