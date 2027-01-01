package top.nkbe.npatch.patch

import com.wind.meditor.core.ManifestEditor
import com.wind.meditor.property.AttributeItem
import com.wind.meditor.property.ModificationProperty
import com.wind.meditor.utils.NodeValue
import org.junit.Assert.assertEquals
import org.junit.Test
import pxb.android.axml.AxmlParser
import pxb.android.axml.AxmlWriter
import pxb.android.axml.NodeVisitor
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class MetadataReplacementTest {

    @Test
    fun replacingMetadataRemovesTheWholeOldNode() {
        var xml = manifest()
        for (i in 0 until 3) {
            val changes = ModificationProperty()
            changes.addDeleteMetaData("npatch")
            changes.addMetaData(ModificationProperty.MetaData("npatch", "new-$i"))
            val output = ByteArrayOutputStream()
            ManifestEditor(ByteArrayInputStream(xml), output, changes).processManifest()
            xml = output.toByteArray()
            val metadata = metadata(xml)
            assertEquals("Replacing metadata must not leave a nameless node", 2, metadata.size)
            assertEquals("keep", metadata[0]["name"])
            assertEquals("untouched", metadata[0]["value"])
            assertEquals("npatch", metadata[1]["name"])
            assertEquals("new-$i", metadata[1]["value"])
        }
    }

    @Test
    fun deletingMetadataDoesNotRemoveUnrelatedEntries() {
        val changes = ModificationProperty().addDeleteMetaData("npatch")
        val output = ByteArrayOutputStream()
        ManifestEditor(ByteArrayInputStream(manifest()), output, changes).processManifest()
        val metadata = metadata(output.toByteArray())
        assertEquals(1, metadata.size)
        assertEquals("keep", metadata[0]["name"])
    }

    @Test
    fun testOverrideLabelAndExtractNativeLibs() {
        val changes = ModificationProperty()
        changes.addApplicationAttribute(AttributeItem(NodeValue.Application.LABEL, "MyCustomAppName"))
        changes.addApplicationAttribute(AttributeItem(NodeValue.Application.EXTRACTNATIVELIBS, java.lang.Boolean.TRUE))
        val output = ByteArrayOutputStream()
        ManifestEditor(ByteArrayInputStream(manifest()), output, changes).processManifest()

        val parser = AxmlParser(output.toByteArray())
        var event: Int
        var label: String? = null
        var extractNativeLibs: Any? = null
        while (parser.next().also { event = it } != AxmlParser.END_FILE) {
            if (event == AxmlParser.START_TAG && "application" == parser.name) {
                for (i in 0 until parser.attrCount) {
                    if ("label" == parser.getAttrName(i)) {
                        label = parser.getAttrValue(i) as String?
                    }
                    if ("extractNativeLibs" == parser.getAttrName(i)) {
                        extractNativeLibs = parser.getAttrValue(i)
                    }
                }
            }
        }
        assertEquals("MyCustomAppName", label)
        assertEquals(java.lang.Boolean.TRUE, extractNativeLibs)
    }

    companion object {
        private const val ANDROID = "http://schemas.android.com/apk/res/android"

        private fun manifest(): ByteArray {
            val writer = AxmlWriter()
            writer.ns("android", ANDROID, 1)
            val root = writer.child(null, "manifest")
            root.attr(null, "package", -1, NodeVisitor.TYPE_STRING, "test.repatch")
            val app = root.child(null, "application")
            addMetadata(app, "npatch", "old")
            addMetadata(app, "keep", "untouched")
            app.end()
            root.end()
            writer.end()
            return writer.toByteArray()
        }

        private fun addMetadata(app: NodeVisitor, name: String, value: String) {
            val node = app.child(null, "meta-data")
            node.attr(ANDROID, "name", 0x01010003, NodeVisitor.TYPE_STRING, name)
            node.attr(ANDROID, "value", 0x01010024, NodeVisitor.TYPE_STRING, value)
            node.end()
        }

        private fun metadata(xml: ByteArray): List<Map<String, Any?>> {
            val result = ArrayList<Map<String, Any?>>()
            val parser = AxmlParser(xml)
            var event: Int
            while (parser.next().also { event = it } != AxmlParser.END_FILE) {
                if (event == AxmlParser.START_TAG && "meta-data" == parser.name) {
                    val attrs = LinkedHashMap<String, Any?>()
                    for (i in 0 until parser.attrCount) {
                        attrs[parser.getAttrName(i)] = parser.getAttrValue(i)
                    }
                    result.add(attrs)
                }
            }
            return result
        }
    }
}
