package de.lulurobb.nckalender.platform.system

import android.util.Xml
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/**
 * [XmlParserFactory] for the CalDAV client (7.4): the pull parser of the platform, so the app ships no XML library.
 * Each call returns a fresh parser with DOCDECL processing and relaxed parsing switched off right away (each in its own
 * try block, a parser that does not know a feature keeps its default): a server answer must never be able to declare
 * entities. The reader of `:remote` switches namespace processing on itself and repeats the two settings.
 */
class AndroidXmlParserFactory : XmlParserFactory {
    override fun newParser(): XmlPullParser {
        val parser = Xml.newPullParser()
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        } catch (_: XmlPullParserException) {
            // Not supported: the default of the parser stays.
        }
        try {
            parser.setFeature(FEATURE_RELAXED, false)
        } catch (_: XmlPullParserException) {
            // Not supported: the default of the parser stays.
        }
        return parser
    }

    private companion object {
        const val FEATURE_RELAXED = "http://xmlpull.org/v1/doc/features.html#relaxed"
    }
}
