package com.pimentel.band9uploader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-JVM localization integrity gate verifying that all 8 supported locales
 * (`en`, `pt-BR`, `es`, `fr`, `de`, `it`, `ru`, `zh-CN`) stay in 100% key and
 * format-specifier parity with the canonical English `values/strings.xml` and
 * `res/xml/locales_config.xml`.
 */
class I18nResourcesParityTest {

    private val formatSpecRegex = Regex("""%(?:(\d+)\$)?([-#+0,(]*\d*(?:\.\d+)?[sdfxX%])""")

    private val localizedFolders = listOf(
        "values-pt-rBR",
        "values-es",
        "values-fr",
        "values-de",
        "values-it",
        "values-ru",
        "values-zh-rCN",
    )

    private val expectedLocaleTags = listOf("en", "pt-BR", "es", "fr", "de", "it", "ru", "zh-CN")

    private fun resDir(): File {
        val direct = File("src/main/res")
        if (direct.isDirectory) return direct
        val nested = File("app/src/main/res")
        if (nested.isDirectory) return nested
        error("Could not locate app/src/main/res from ${File(".").absolutePath}")
    }

    private fun parseStringsXml(file: File): Pair<Map<String, String>, Set<String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val translatable = LinkedHashMap<String, String>()
        val nonTranslatable = LinkedHashSet<String>()
        for (i in 0 until nodes.length) {
            val elem = nodes.item(i) as org.w3c.dom.Element
            val name = elem.getAttribute("name")
            val isNonTrans = elem.getAttribute("translatable") == "false"
            if (isNonTrans) {
                nonTranslatable.add(name)
            } else {
                translatable[name] = elem.textContent.orEmpty()
            }
        }
        return translatable to nonTranslatable
    }

    private fun extractSpecifiers(value: String): List<String> =
        formatSpecRegex.findAll(value)
            .filter { it.groupValues[2] != "%" }
            .map { "${it.groupValues[1]}:${it.groupValues[2].last()}" }
            .sorted()
            .toList()

    @Test
    fun allLocalesHaveExactKeyAndFormatSpecifierParity() {
        val res = resDir()
        val (enStrings, enNonTrans) = parseStringsXml(File(res, "values/strings.xml"))
        assertTrue("Expected non-empty base English strings", enStrings.size >= 500)
        assertTrue("app_name should be non-translatable", "app_name" in enNonTrans)

        for (folder in localizedFolders) {
            val file = File(res, "$folder/strings.xml")
            assertTrue("Missing localized file: ${file.path}", file.isFile)
            val (locStrings, locNonTrans) = parseStringsXml(file)
            assertTrue(
                "$folder should not duplicate translatable=\"false\" keys: $locNonTrans",
                locNonTrans.isEmpty(),
            )
            assertEquals("$folder key set mismatch", enStrings.keys, locStrings.keys)

            for ((key, enVal) in enStrings) {
                val locVal = locStrings[key].orEmpty()
                assertTrue("$folder/$key must not be blank", locVal.isNotBlank())
                val enSpecs = extractSpecifiers(enVal)
                assertEquals(
                    "$folder/$key format specifiers mismatch",
                    enSpecs,
                    extractSpecifiers(locVal),
                )
                if (enSpecs.isNotEmpty()) {
                    val dummyArgs = buildDummyArgs(enSpecs)
                    try {
                        String.format(java.util.Locale.US, locVal, *dummyArgs)
                    } catch (e: Exception) {
                        throw AssertionError("String.format failed for $folder/$key ('$locVal'): ${e.message}", e)
                    }
                }
            }
        }
    }

    private fun buildDummyArgs(specs: List<String>): Array<Any> {
        val byIndex = LinkedHashMap<Int, Any>()
        var autoIdx = 1
        for (spec in specs) {
            val parts = spec.split(':')
            val idx = parts[0].toIntOrNull() ?: autoIdx++
            val conv = parts[1].first()
            byIndex[idx] = when (conv) {
                'd' -> 42
                'f' -> 5.6
                else -> "sample"
            }
        }
        val maxIdx = byIndex.keys.maxOrNull() ?: return emptyArray()
        return Array(maxIdx) { i -> byIndex[i + 1] ?: "sample" }
    }

    @Test
    fun localesConfigDeclaresAllEightSupportedLocales() {
        val file = File(resDir(), "xml/locales_config.xml")
        assertTrue("Missing res/xml/locales_config.xml", file.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("locale")
        val tags = mutableListOf<String>()
        for (i in 0 until nodes.length) {
            val elem = nodes.item(i) as org.w3c.dom.Element
            tags.add(elem.getAttribute("android:name"))
        }
        assertEquals(expectedLocaleTags, tags)
    }
}
