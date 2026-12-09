package my.github.MrxSiN.pixellockscreenevolved.diagnostics

/**
 * The classes of a host, as far as a contract check needs to see them.
 *
 * [ContractAnalyzer] reads a host through this rather than through a class
 * loader, so the same check runs inside the running host ([ReflectedHostTypes])
 * and, on a desk, against a description of a host build read off a device
 * ([HostDescriptor]).
 */
fun interface HostTypes {

    /** The class by binary name, or null when the host has none. */
    fun find(name: String): HostType?
}

/** One host class: what it extends and the members it declares itself. */
interface HostType {

    val name: String

    /** The class it extends, or null for `java.lang.Object` and interfaces. */
    val superclass: HostType?

    val fields: Set<String>

    val methods: List<MethodShape>

    /** Whether it declares a method [name], taking [parameters] where they are given. */
    fun declaresMethod(name: String, parameters: List<String>?): Boolean =
        methods.any { it.name == name && (parameters == null || it.parameters == parameters) }

    /** This class, then each class above it. */
    fun hierarchy(): Sequence<HostType> = generateSequence(this) { it.superclass }
}

/** A declared method: its name and its parameters' binary type names. */
data class MethodShape(val name: String, val parameters: List<String>)

/**
 * The running host's classes, read by reflection.
 *
 * Each class is loaded once by name, a missing one included (`Class.forName` throws for it, which is slow), and
 * its members only when asked for, since the same base classes (a view, a coroutine) sit under many contracts. A
 * method check looks only at the methods of that name and reads their parameter types only when the contract names
 * them: a whole class's shapes, `View`'s thousand-odd methods among them, are built only for a full description
 * ([methods]). This is most of what SystemUI's start-up check costs.
 *
 * @param load the host's class by binary name, or null when it has none.
 */
class ReflectedHostTypes(private val load: (String) -> Class<*>?) : HostTypes {

    private val types = HashMap<Class<*>, HostType>()
    private val named = HashMap<String, HostType?>()

    override fun find(name: String): HostType? =
        if (name in named) named[name] else load(name)?.let(::typeOf).also { named[name] = it }

    private fun typeOf(type: Class<*>): HostType = types.getOrPut(type) { Reflected(type) }

    private inner class Reflected(private val type: Class<*>) : HostType {
        override val name: String get() = type.name
        override val superclass: HostType? get() = type.superclass?.let(::typeOf)
        override val fields: Set<String> by lazy { type.declaredFields.mapTo(HashSet()) { it.name } }
        override val methods: List<MethodShape> by lazy {
            type.declaredMethods.map { method -> MethodShape(method.name, method.parameterTypes.map(Class<*>::getName)) }
        }
        private val byName: Map<String, List<java.lang.reflect.Method>> by lazy { type.declaredMethods.groupBy { it.name } }

        override fun declaresMethod(name: String, parameters: List<String>?): Boolean {
            val candidates = byName[name] ?: return false
            if (parameters == null) return true
            return candidates.any { method ->
                val types = method.parameterTypes
                types.size == parameters.size && types.indices.all { types[it].name == parameters[it] }
            }
        }
    }
}
