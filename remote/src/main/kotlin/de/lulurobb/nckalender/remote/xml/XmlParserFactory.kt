package de.lulurobb.nckalender.remote.xml

import org.xmlpull.v1.XmlPullParser

/**
 * Port for the XML pull parser (architektur 4, 7.4). On Android the platform parser (`android.util.Xml.newPullParser()`)
 * is used, tests use kxml2's `KXmlParser`. kxml2 is a compile-only dependency of this module and never reaches the
 * app's runtime classpath.
 *
 * Each call returns a fresh parser. The reader turns on namespace processing itself.
 */
fun interface XmlParserFactory {
    fun newParser(): XmlPullParser
}
