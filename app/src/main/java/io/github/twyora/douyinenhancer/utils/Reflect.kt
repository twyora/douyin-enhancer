package io.github.twyora.douyinenhancer.utils

import com.highcapable.kavaref.KavaRef.Companion.resolve
import com.highcapable.kavaref.extension.ArrayClass
import com.highcapable.kavaref.extension.classOf
import com.highcapable.kavaref.extension.toClass as KavaRefExt_toClass
import com.highcapable.kavaref.resolver.FieldResolver
import com.highcapable.kavaref.resolver.MethodResolver
import kotlin.reflect.KClass

object Reflect {

    // ---- data classes ----

    data class Field(val name: String?)

    data class Method(val name: String?, val parameters: List<String>?)

    // ---- type conversion ----

    @JvmOverloads
    fun String.toClass(loader: ClassLoader? = null, initialize: Boolean = false): Class<*> {
        // KavaRef's toClass doesn't support primitive types and JVM descriptors, manually handle them here
        return when (this) {
            "I", "int" -> classOf<Int>()

            "Z", "boolean" -> classOf<Boolean>()

            "B", "byte" -> classOf<Byte>()

            "C", "char" -> classOf<Char>()

            "S", "short" -> classOf<Short>()

            "J", "long" -> classOf<Long>()

            "F", "float" -> classOf<Float>()

            "D", "double" -> classOf<Double>()

            "V", "void" -> Void.TYPE

            else -> {
                if (this.startsWith("L") && this.endsWith(";")) {
                    this.substring(1, this.length - 1).replace("/", ".").KavaRefExt_toClass(loader, initialize)
                } else if (this.endsWith("[]")) {
                    val dimensionCount = Regex("(\\[])+$").find(this)?.value?.length?.div(2) ?: 0
                    var arrayClass = this.substring(0, this.length - dimensionCount * 2).toClass(loader, initialize)
                    repeat(dimensionCount) {
                        arrayClass = ArrayClass(arrayClass) as Class<*>
                    }
                    arrayClass
                } else {
                    this.KavaRefExt_toClass(loader, initialize)
                }
            }
        }
    }

    @JvmOverloads
    fun String.toClassOrNull(loader: ClassLoader? = null, initialize: Boolean = false) = runCatching {
        this.toClass(loader, initialize)
    }.getOrNull()

    @JvmOverloads
    fun Iterable<String>.toClasses(loader: ClassLoader? = null, initialize: Boolean = false): Array<Class<*>> = this.map {
        it.toClass(loader, initialize)
    }.toTypedArray()

    @JvmOverloads
    fun Iterable<String>.toClassesOrNull(loader: ClassLoader? = null, initialize: Boolean = false): Array<Class<*>>? = runCatching {
        this.toClasses(loader, initialize)
    }.getOrNull()

    @JvmOverloads
    fun Array<String>.toClasses(loader: ClassLoader? = null, initialize: Boolean = false): Array<Class<*>> = Array(size) {
        get(it).toClass(loader, initialize)
    }

    @JvmOverloads
    fun Array<String>.toClassesOrNull(loader: ClassLoader? = null, initialize: Boolean = false): Array<Class<*>>? = runCatching {
        this.toClasses(loader, initialize)
    }.getOrNull()

    // ---- java class reflection ----

    fun <T : Any> Class<T>.resolveField(field: Field): FieldResolver<T> {
        if (field.name.isNullOrBlank()) {
            throw IllegalArgumentException("cannot determine which field to resolve on ${this.name}, name is null or blank")
        }
        return this.resolve().firstField {
            name = field.name
            superclass()
        }
    }

    fun <T : Any> Class<T>.resolveFieldOrNull(field: Field): FieldResolver<T>? = runCatching {
        this.resolveField(field)
    }.getOrNull()

    fun <T : Any> Class<T>.resolveMethod(method: Method): MethodResolver<T> {
        if (method.name.isNullOrBlank()) {
            throw IllegalArgumentException("cannot determine which method to resolve on ${this.name}, name is null or blank")
        }
        return this.resolve().firstMethod {
            name = method.name
            method.parameters?.let {
                if (it.isEmpty()) {
                    emptyParameters()
                } else {
                    parameters(*it.toClasses(this@resolveMethod.classLoader))
                }
            }
            superclass()
        }
    }

    fun <T : Any> Class<T>.resolveMethodOrNull(method: Method): MethodResolver<T>? = runCatching {
        this.resolveMethod(method)
    }.getOrNull()

    @JvmName("getStaticFieldTyped")
    inline fun <reified T> Class<*>.getStaticField(field: Field): T? = getStaticField(field) as T?

    @JvmName("getStaticFieldOrNullTyped")
    inline fun <reified T> Class<*>.getStaticFieldOrNull(field: Field): T? = getStaticFieldOrNull(field) as? T?

    fun Class<*>.getStaticField(field: Field): Any? = this.resolveField(field).get()

    fun Class<*>.getStaticFieldOrNull(field: Field): Any? = runCatching {
        getStaticField(field)
    }.getOrNull()

    fun Class<*>.setStaticField(field: Field, value: Any?) = this.resolveField(field).set(value)

    fun Class<*>.setStaticFieldQuietly(field: Field, value: Any?) {
        runCatching {
            setStaticField(field, value)
        }
    }

    @JvmName("invokeStaticMethodTyped")
    inline fun <reified T> Class<*>.invokeStaticMethod(method: Method, vararg args: Any?): T? = invokeStaticMethod(method, *args) as T?

    @JvmName("invokeStaticMethodOrNullTyped")
    inline fun <reified T> Class<*>.invokeStaticMethodOrNull(method: Method, vararg args: Any?): T? =
        invokeStaticMethodOrNull(method, *args) as? T?

    fun Class<*>.invokeStaticMethod(method: Method, vararg args: Any?): Any? = this.resolveMethod(method).invoke(*args)

    fun Class<*>.invokeStaticMethodOrNull(method: Method, vararg args: Any?): Any? = runCatching {
        invokeStaticMethod(method, *args)
    }.getOrNull()

    fun Class<*>.invokeStaticMethodOnly(method: Method, vararg args: Any?) {
        this.invokeStaticMethod(method, *args)
    }

    fun Class<*>.invokeStaticMethodOnlyQuietly(method: Method, vararg args: Any?) {
        runCatching {
            this.invokeStaticMethodOnly(method, *args)
        }
    }

    // ---- kotlin class reflection ----

    fun <T : Any> KClass<T>.resolveField(field: Field): FieldResolver<T> = this.java.resolveField(field)

    fun <T : Any> KClass<T>.resolveFieldOrNull(field: Field): FieldResolver<T>? = this.java.resolveFieldOrNull(field)

    fun <T : Any> KClass<T>.resolveMethod(method: Method): MethodResolver<T> = this.java.resolveMethod(method)

    fun <T : Any> KClass<T>.resolveMethodOrNull(method: Method): MethodResolver<T>? = this.java.resolveMethodOrNull(method)

    @JvmName("getStaticFieldTyped")
    inline fun <reified T> KClass<*>.getStaticField(field: Field): T? = getStaticField(field) as T?

    @JvmName("getStaticFieldOrNullTyped")
    inline fun <reified T> KClass<*>.getStaticFieldOrNull(field: Field): T? = getStaticFieldOrNull(field) as? T?

    fun KClass<*>.getStaticField(field: Field): Any? = this.java.getStaticField(field)

    fun KClass<*>.getStaticFieldOrNull(field: Field): Any? = runCatching {
        getStaticField(field)
    }.getOrNull()

    fun KClass<*>.setStaticField(field: Field, value: Any?) = this.java.setStaticField(field, value)

    fun KClass<*>.setStaticFieldQuietly(field: Field, value: Any?) {
        runCatching {
            setStaticField(field, value)
        }
    }

    @JvmName("invokeStaticMethodTyped")
    inline fun <reified T> KClass<*>.invokeStaticMethod(method: Method, vararg args: Any?): T? = invokeStaticMethod(method, *args) as T?

    @JvmName("invokeStaticMethodOrNullTyped")
    inline fun <reified T> KClass<*>.invokeStaticMethodOrNull(method: Method, vararg args: Any?): T? =
        invokeStaticMethodOrNull(method, *args) as? T?

    fun KClass<*>.invokeStaticMethod(method: Method, vararg args: Any?): Any? = this.java.invokeStaticMethod(method, *args)

    fun KClass<*>.invokeStaticMethodOrNull(method: Method, vararg args: Any?): Any? = runCatching {
        invokeStaticMethod(method, *args)
    }.getOrNull()

    fun KClass<*>.invokeStaticMethodOnly(method: Method, vararg args: Any?) {
        this.java.invokeStaticMethodOnly(method, *args)
    }

    fun KClass<*>.invokeStaticMethodOnlyQuietly(method: Method, vararg args: Any?) {
        runCatching {
            this.invokeStaticMethodOnly(method, *args)
        }
    }

    // ---- instance reflection ----

    fun <T : Any> T.resolveField(field: Field): FieldResolver<T> {
        @Suppress("UNCHECKED_CAST")
        val thisClass = this::class.java as Class<T>
        return thisClass.resolveField(field).of(this)
    }

    fun <T : Any> T.resolveFieldOrNull(field: Field): FieldResolver<T>? {
        @Suppress("UNCHECKED_CAST")
        val thisClass = this::class.java as Class<T>
        return thisClass.resolveFieldOrNull(field)?.of(this)
    }

    fun <T : Any> T.resolveMethod(method: Method): MethodResolver<T> {
        @Suppress("UNCHECKED_CAST")
        val thisClass = this::class.java as Class<T>
        return thisClass.resolveMethod(method).of(this)
    }

    fun <T : Any> T.resolveMethodOrNull(method: Method): MethodResolver<T>? {
        @Suppress("UNCHECKED_CAST")
        val thisClass = this::class.java as Class<T>
        return thisClass.resolveMethodOrNull(method)?.of(this)
    }

    @JvmName("getFieldTyped")
    inline fun <reified T> Any.getField(field: Field): T? = getField(field) as T?

    @JvmName("getFieldOrNullTyped")
    inline fun <reified T> Any.getFieldOrNull(field: Field): T? = getFieldOrNull(field) as? T?

    fun Any.getField(field: Field): Any? = this.resolveField(field).get()

    fun Any.getFieldOrNull(field: Field): Any? = runCatching {
        getField(field)
    }.getOrNull()

    fun Any.setField(field: Field, value: Any?) = this.resolveField(field).set(value)

    fun Any.setFieldQuietly(field: Field, value: Any?) {
        runCatching {
            setField(field, value)
        }
    }

    @JvmName("invokeMethodTyped")
    inline fun <reified T> Any.invokeMethod(method: Method, vararg args: Any?): T? = invokeMethod(method, *args) as T?

    @JvmName("invokeMethodOrNullTyped")
    inline fun <reified T> Any.invokeMethodOrNull(method: Method, vararg args: Any?): T? = invokeMethodOrNull(method, *args) as? T?

    fun Any.invokeMethod(method: Method, vararg args: Any?): Any? = this.resolveMethod(method).invoke(*args)

    fun Any.invokeMethodOrNull(method: Method, vararg args: Any?): Any? = runCatching {
        invokeMethod(method, *args)
    }.getOrNull()

    fun Any.invokeMethodOnly(method: Method, vararg args: Any?) {
        this.invokeMethod(method, *args)
    }

    fun Any.invokeMethodOnlyQuietly(method: Method, vararg args: Any?) {
        runCatching {
            this.invokeMethodOnly(method, *args)
        }
    }
}
