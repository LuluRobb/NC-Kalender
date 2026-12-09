package de.lulurobb.nckalender.ical.text

/**
 * Lossless iCalendar text tree (TE-13).
 *
 * The tree keeps the original physical lines of every property, component line and unparseable line, so a
 * document that was parsed and written without changes comes out identical (apart from line endings, which
 * are always CRLF). Only properties that were created or replaced are serialized anew.
 */
sealed interface IcsNode

/** Thrown only when the text contains no VCALENDAR component at all. */
class IcsParseException(message: String) : RuntimeException(message)

/** One parameter of a property. [name] is upper case when it comes from the parser; values are unquoted. */
data class IcsParameter(val name: String, val values: List<String>) {
    constructor(name: String, value: String) : this(name, listOf(value))

    /** First value or null if the parameter has none (a bare `NAME` without `=`). */
    val value: String? get() = values.firstOrNull()
}

/**
 * A component such as VCALENDAR, VEVENT, VALARM or VTIMEZONE, including unknown ones.
 *
 * [name] is upper case. [children] holds properties, sub-components and unparseable lines in the original order.
 */
class IcsComponent(name: String, val children: MutableList<IcsNode> = mutableListOf()) : IcsNode {

    val name: String = name.uppercase()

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
     * Further properties of the same name stay untouched. Replacing with the identical object does nothing.
     */
    fun setProperty(property: IcsProperty) {
        val index = children.indexOfFirst { it is IcsProperty && it.name == property.name }
        if (index < 0) addProperty(property) else if (children[index] !== property) children[index] = property
    }

    /** Adds a property after the last existing property, i.e. before the first sub-component. */
    fun addProperty(property: IcsProperty) {
        val lastProperty = children.indexOfLast { it is IcsProperty }
        children.add(lastProperty + 1, property)
    }

    /** Removes all direct properties with this name (case-insensitive); true if any was removed. */
    fun removeProperties(name: String): Boolean =
        children.removeAll { it is IcsProperty && it.name.equals(name, ignoreCase = true) }

    /** Deep copy. Properties are immutable and shared; they keep their original lines. */
    fun deepCopy(): IcsComponent {
        val copy = IcsComponent(name, children.mapTo(mutableListOf()) { if (it is IcsComponent) it.deepCopy() else it })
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
 * made through the public constructor or the `with...` functions are new and get serialized (and folded) on write.
 *
 * @param name upper case property name (a group prefix such as `item1.` is part of the name)
 */
class IcsProperty internal constructor(
    name: String,
    val params: List<IcsParameter>,
    val value: String,
    /** Original physical lines (folding included); null = new or changed. */
    internal val rawLines: List<String>?,
) : IcsNode {

    /** A new property that is serialized on write. */
    constructor(name: String, params: List<IcsParameter> = emptyList(), value: String) : this(name, params, value, null)

    val name: String = name.uppercase()

    /** True while the property still has the original text of the parsed document. */
    val isOriginal: Boolean get() = rawLines != null

    /** The parameter with this name (case-insensitive) or null. */
    fun param(name: String): IcsParameter? = params.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** First value of the parameter with this name or null. */
    fun paramValue(name: String): String? = param(name)?.value

    /** Same property with a new raw value; returns `this` (keeping the original lines) if the value is equal. */
    fun withValue(newValue: String): IcsProperty =
        if (newValue == value) this else IcsProperty(name, params, newValue, null)

    /** Same property with a parameter set or replaced; returns `this` if nothing changes. */
    fun withParam(parameter: IcsParameter): IcsProperty {
        val index = params.indexOfFirst { it.name.equals(parameter.name, ignoreCase = true) }
        val newParams = when {
            index < 0 -> params + parameter
            params[index].values == parameter.values -> return this
            else -> params.toMutableList().also { it[index] = parameter.copy(name = params[index].name) }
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

/** A line the parser could not read as property or component line (blank, no colon, stray END). Written as is. */
class IcsUnparsed(val rawLines: List<String>) : IcsNode {
    override fun toString(): String = "IcsUnparsed(${rawLines.size} lines)"
}

/**
 * A parsed iCalendar text. [root] is the (first) VCALENDAR component.
 *
 * Lines before the VCALENDAR, text after it (for example a second VCALENDAR) and the missing final line break
 * are remembered so that an unchanged document is written back identically.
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
