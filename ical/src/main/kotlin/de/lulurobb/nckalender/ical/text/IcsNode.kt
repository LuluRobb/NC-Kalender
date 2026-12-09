package de.lulurobb.nckalender.ical.text

import de.lulurobb.nckalender.ical.value.IcsText

/**
 * Lossless iCalendar text tree (TE-13).
 *
 * The tree keeps the original physical lines of every property, component line and unparseable line, so a
 * document that was parsed and written without changes comes out identical (apart from line endings, which
 * are always CRLF). Only properties that were created or replaced are serialized anew.
 *
 * Mutability and threads: [IcsProperty], [IcsParameter] and [IcsUnparsed] are immutable. [IcsComponent] and
 * [IcsDocument] are mutable and not thread-safe. Share only immutable snapshots (a [IcsComponent.deepCopy])
 * between threads and never modify a tree that another thread reads.
 *
 * Equality: nodes have identity equality (two components with the same content are different objects), which
 * is what the editor needs to find and replace a node. Compare content through the values, or through the
 * written text (`IcsWriter`).
 *
 * Moving or copying into another document keeps the original lines: properties are immutable and may be
 * shared by several trees. A component is mutable and must not be a child of two trees, so add
 * `component.deepCopy()` (which keeps the original lines of everything below it) to the other tree.
 */
sealed interface IcsNode

/** Thrown only when the text contains no VCALENDAR component at all. */
class IcsParseException(message: String) : RuntimeException(message)

/**
 * One parameter of a property. The [name] is stored in upper case, so names compare case-insensitively.
 * [values] are unquoted and decoded (RFC 6868: `^n`, `^'`, `^^`); the writer quotes and encodes them again.
 * Content equality (name and values).
 */
class IcsParameter(name: String, values: List<String>) {
    constructor(name: String, value: String) : this(name, listOf(value))

    val name: String = name.uppercase()

    /** A defensive copy of the values given. */
    val values: List<String> = values.toList()

    /** First value or null if the parameter has none (a bare `NAME` without `=`). */
    val value: String? get() = values.firstOrNull()

    override fun equals(other: Any?): Boolean = other is IcsParameter && other.name == name && other.values == values

    override fun hashCode(): Int = 31 * name.hashCode() + values.hashCode()

    override fun toString(): String = "IcsParameter($name, $values)"
}

/**
 * A component such as VCALENDAR, VEVENT, VALARM or VTIMEZONE, including unknown ones.
 *
 * [name] is upper case. [children] holds properties, sub-components and unparsed lines in the original order.
 * The list given to the constructor is copied.
 */
class IcsComponent(name: String, children: List<IcsNode> = emptyList()) : IcsNode {

    val name: String = name.uppercase()

    /** The children in document order; modify it to add, remove or reorder nodes. */
    val children: MutableList<IcsNode> = ArrayList(children)

    /** Original BEGIN line(s); null = write `BEGIN:NAME`. */
    internal var beginLines: List<String>? = null

    /** Original END line(s); null = write `END:NAME` (also the case for a missing END that the parser added). */
    internal var endLines: List<String>? = null

    /** All direct properties with this name (case-insensitive), in document order. */
    fun properties(name: String): List<IcsProperty> =
        children.filterIsInstance<IcsProperty>().filter { it.name.equals(name, ignoreCase = true) }

    /** The first direct property with this name or null. */
    fun property(name: String): IcsProperty? =
        children.firstOrNull { it is IcsProperty && it.name.equals(name, ignoreCase = true) } as IcsProperty?

    /** All direct sub-components, optionally only those with this name. */
    fun components(name: String? = null): List<IcsComponent> =
        children.filterIsInstance<IcsComponent>().filter { name == null || it.name.equals(name, ignoreCase = true) }

    /** The first direct sub-component with this name or null. */
    fun component(name: String): IcsComponent? =
        children.firstOrNull { it is IcsComponent && it.name.equals(name, ignoreCase = true) } as IcsComponent?

    /**
     * Replaces the first property with the same name in place, or adds it (see [addProperty]) when there is none.
     * Further properties of the same name stay untouched. If the existing property has the same name,
     * parameters and value, it stays as it is and keeps its original lines: setting an unchanged value never
     * rewrites a line.
     */
    fun setProperty(property: IcsProperty) {
        val index = children.indexOfFirst { it is IcsProperty && it.name == property.name }
        if (index < 0) {
            addProperty(property)
            return
        }
        val existing = children[index] as IcsProperty
        if (existing !== property && !(existing.params == property.params && existing.value == property.value)) {
            children[index] = property
        }
    }

    /**
     * Sets a TEXT property from plain (unescaped) text: the text is escaped here, and the parameters of an
     * existing property (for example `LANGUAGE`) are kept. An unchanged text leaves the original lines alone.
     */
    fun setText(name: String, text: String) {
        val existing = property(name)
        val escaped = IcsText.escape(text)
        setProperty(existing?.withValue(escaped) ?: IcsProperty(name, value = escaped))
    }

    /**
     * Adds a property after the last property that comes before the first sub-component (or after the last
     * property if there is no sub-component).
     */
    fun addProperty(property: IcsProperty) {
        val firstComponent = children.indexOfFirst { it is IcsComponent }
        val limit = if (firstComponent < 0) children.size else firstComponent
        val lastProperty = children.subList(0, limit).indexOfLast { it is IcsProperty }
        children.add(lastProperty + 1, property)
    }

    /** Removes all direct properties with this name (case-insensitive); true if any was removed. */
    fun removeProperties(name: String): Boolean =
        children.removeAll { it is IcsProperty && it.name.equals(name, ignoreCase = true) }

    /**
     * Deep copy, independent of this tree (own children lists, own sub-components). Properties are immutable
     * and shared; they keep their original lines, as do the BEGIN and END lines.
     */
    fun deepCopy(): IcsComponent {
        val copy = IcsComponent(name, children.map { if (it is IcsComponent) it.deepCopy() else it })
        copy.beginLines = beginLines
        copy.endLines = endLines
        return copy
    }

    override fun toString(): String = "IcsComponent($name, ${children.size} children)"
}

/**
 * A content line. [value] is the raw value text, still escaped (see `IcsText`). Immutable.
 *
 * Properties made by the parser keep their original physical lines and are written back unchanged. Properties
 * made through the public constructor or the `with...` functions are new and get serialized (and folded) on
 * write. A parsed property whose lines needed re-reading (a fold inside a multi-byte character, or bytes
 * that are not UTF-8) is also marked as new, so the writer produces its correct content.
 *
 * @param name upper case property name (a group prefix such as `item1.` is part of the name)
 */
class IcsProperty internal constructor(
    name: String,
    params: List<IcsParameter>,
    val value: String,
    /** Original physical lines (folding included); null = new or changed. */
    internal val rawLines: List<String>?,
) : IcsNode {

    /** A new property that is serialized on write. */
    constructor(name: String, params: List<IcsParameter> = emptyList(), value: String) : this(name, params, value, null)

    val name: String = name.uppercase()

    /** A defensive copy of the parameters given. */
    val params: List<IcsParameter> = params.toList()

    /** True while the property still has the original text of the parsed document. */
    val isOriginal: Boolean get() = rawLines != null

    /** The parameter with this name (case-insensitive) or null. */
    fun param(name: String): IcsParameter? = params.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** First value of the parameter with this name or null. */
    fun paramValue(name: String): String? = param(name)?.value

    /** The value as plain text: unescaped (`IcsText.unescape`). */
    fun text(): String = IcsText.unescape(value)

    /** Same property with a new raw (already escaped) value; returns `this` (original lines kept) if equal. */
    fun withValue(newValue: String): IcsProperty =
        if (newValue == value) this else IcsProperty(name, params, newValue, null)

    /** Same property with a new plain text, escaped here; returns `this` if the escaped value is equal. */
    fun withText(plainText: String): IcsProperty = withValue(IcsText.escape(plainText))

    /** Same property with a parameter set or replaced; returns `this` if nothing changes. */
    fun withParam(parameter: IcsParameter): IcsProperty {
        val index = params.indexOfFirst { it.name == parameter.name }
        val newParams = when {
            index < 0 -> params + parameter
            params[index].values == parameter.values -> return this
            else -> params.toMutableList().also { it[index] = parameter }
        }
        return IcsProperty(name, newParams, value, null)
    }

    /** Same property without this parameter; returns `this` if it had none. */
    fun withoutParam(name: String): IcsProperty {
        val newParams = params.filterNot { it.name.equals(name, ignoreCase = true) }
        return if (newParams.size == params.size) this else IcsProperty(this.name, newParams, value, null)
    }

    /** Same name, new parameters and value, always serialized anew. */
    fun replaced(newParams: List<IcsParameter>, newValue: String): IcsProperty = IcsProperty(name, newParams, newValue, null)

    override fun toString(): String = "IcsProperty($name, ${params.size} params, ${value.length} chars)"
}

/**
 * A line (or folded group of lines) the parser could not read as property or component line: blank lines,
 * lines without a colon, a stray END, a BEGIN without a name or beyond the nesting limit. Written as is.
 * Immutable; the list given is copied.
 */
class IcsUnparsed(rawLines: List<String>) : IcsNode {
    val rawLines: List<String> = rawLines.toList()

    override fun toString(): String = "IcsUnparsed(${rawLines.size} lines)"
}

/**
 * A parsed iCalendar text. [root] is a VCALENDAR component.
 *
 * Lines before the VCALENDAR, text after it (for `IcsParser.parse`: everything after the first calendar,
 * for example a second VCALENDAR) and the missing final line break are remembered, so an unchanged document
 * is written back identically. `IcsParser.parseAll` returns every VCALENDAR of a text as its own document.
 */
class IcsDocument(val root: IcsComponent) {

    /** Lines before BEGIN:VCALENDAR. */
    internal var preamble: List<String> = emptyList()

    /** Lines after END:VCALENDAR. */
    internal var epilogue: List<String> = emptyList()

    /** False if the parsed text did not end with a line break. */
    internal var endsWithLineBreak: Boolean = true

    /** The VEVENT components of the root. */
    val events: List<IcsComponent> get() = root.components("VEVENT")

    /** Deep copy (see [IcsComponent.deepCopy]). */
    fun deepCopy(): IcsDocument {
        val copy = IcsDocument(root.deepCopy())
        copy.preamble = preamble
        copy.epilogue = epilogue
        copy.endsWithLineBreak = endsWithLineBreak
        return copy
    }

    override fun toString(): String = "IcsDocument(${root.children.size} children)"
}
