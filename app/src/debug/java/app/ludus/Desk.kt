package app.ludus

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import app.ludus.core.House
import app.ludus.core.Words
import java.io.File

/**
 * Runs [Gallery] on a computer, drawing with the same engine that Android Studio's previews use:
 * Desk <where layoutlib-runtime was unpacked> <app/src/main> <where to put the pictures> <what to show>
 */
fun main(args: Array<String>) {
    val (rt, app, out, want) = args.toList()
    val lib = "com.android.layoutlib.bridge.Bridge"
    val bridge = Class.forName(lib).getDeclaredConstructor().newInstance()
    val props = File(rt, "build.prop").readLines().filter { "=" in it && !it.startsWith("#") }.associate { it.substringBefore("=") to it.substringAfter("=") }
    val icu = File(rt, "data/icu").listFiles()!!.first { it.name.endsWith(".dat") }.path
    val init = Class.forName(lib).methods.first { it.name == "init" }
    val native = File(rt, "data/linux/lib64").path
    val log = java.lang.reflect.Proxy.newProxyInstance(bridge.javaClass.classLoader, arrayOf(Class.forName("com.android.ide.common.rendering.api.ILayoutLog"))) { _, m, a -> if (m.name == "error" || m.name == "fidelityWarning") println("${m.name}: ${a?.drop(1)?.take(2)}"); null }
    val values = init.parameterTypes.mapIndexed { i, t ->
        when {
            t == File::class.java -> File(rt, "data/fonts")
            t == Array<String>::class.java -> File(rt, "data/keyboards").listFiles()?.map { it.path }?.toTypedArray() ?: emptyArray<String>()
            t == String::class.java -> if (init.parameterTypes.take(i).none { it == String::class.java }) native else if (init.parameterTypes.take(i).count { it == String::class.java } == 1) icu else File(rt, "data/hyphen-data").path
            Map::class.java.isAssignableFrom(t) -> if (i == 0) props else emptyMap<String, Any>()
            else -> log
        }
    }
    check(init.invoke(bridge, *values.toTypedArray()) == true) { "the drawing engine didn't start" }
    runCatching { Class.forName(lib).getMethod("prepareThread").invoke(null) }
    // Breaking lines asks which version of Android the app was made for, so there has to be an app to ask.
    val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
    val context = Class.forName("com.android.layoutlib.bridge.android.BridgeContext")
    val fake = unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, context)
    context.declaredFields.first { it.type == android.content.pm.ApplicationInfo::class.java }.apply { isAccessible = true }.set(fake, android.content.pm.ApplicationInfo().apply { targetSdkVersion = 36 })
    context.declaredFields.first { it.type == android.content.res.Configuration::class.java }.apply { isAccessible = true }.set(fake, android.content.res.Configuration().apply { setToDefaults(); setLocale(java.util.Locale.UK) })
    val session = Class.forName("com.android.layoutlib.bridge.SessionInteractiveData")
    context.declaredFields.first { it.type == session }.apply { isAccessible = true }.set(fake, session.getDeclaredConstructor().apply { isAccessible = true }.newInstance())
    Class.forName("com.android.layoutlib.bridge.impl.RenderAction").declaredFields.first { it.type == context && java.lang.reflect.Modifier.isStatic(it.modifiers) }.apply { isAccessible = true }.set(null, fake)
    val fonts = R.font::class.java.fields.associate { it.getInt(null) to it.name }
    val shelf = Shelf({ id, weight -> File(app, "res/font/${fonts.getValue(id)}.ttf").let { if (weight == 0) Typeface.createFromFile(it) else Shelf.heavy(android.graphics.fonts.Font.Builder(it), weight) } }, { File(app, "assets/$it").inputStream() })
    val allow = Class.forName("android.graphics.BaseCanvas").declaredMethods.first { "HwFeaturesInSwMode" in it.name && it.parameterTypes.toList() == listOf(java.lang.Boolean.TYPE) }.apply { isAccessible = true }
    val house = House.entries.toSet()
    Gallery(shelf, File(out), { File(app, "assets/taste.txt").useLines { Words.read(it, House.RUDE in house) } }, ::println) { w, h, draw ->
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> draw(Canvas(b).also { allow.invoke(it, true) }) }
    }.run(want)
    // The engine leaves threads running.
    Runtime.getRuntime().halt(0)
}
