package com.xiaowei.player.data.xi

import android.content.Context
import android.content.SharedPreferences
import android.util.Xml
import com.xiaowei.player.data.db.AppDatabase
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

object XiPrefs {
    private val instances = HashMap<String, XiSharedPreferences>()

    @Synchronized
    fun get(context: Context, name: String): SharedPreferences {
        return instances.getOrPut(name) {
            XiSharedPreferences(context.applicationContext, name)
        }
    }

    @Synchronized
    fun delete(context: Context, name: String) {
        instances.remove(name)
        AppDatabase.get(context).delete(XiStore.TABLE_PREFS, name)
    }
}

private const val TYPE_STRING = 1
private const val TYPE_INT = 2
private const val TYPE_LONG = 3
private const val TYPE_FLOAT = 4
private const val TYPE_BOOLEAN = 5
private const val TYPE_STRING_SET = 6

internal fun legacyPrefsDirs(context: Context): List<File> {
    val dirs = LinkedHashSet<File>()
    runCatching { dirs.add(File(context.applicationInfo.dataDir, "shared_prefs")) }
    runCatching { dirs.add(File(context.filesDir.parentFile, "shared_prefs")) }
    return dirs.filter { it.isDirectory }
}

internal fun legacyPrefsFile(context: Context, name: String): File? =
    legacyPrefsDirs(context).firstNotNullOfOrNull { dir -> File(dir, "$name.xml").takeIf { it.isFile } }

internal fun importLegacyPrefsXml(context: Context, db: AppDatabase, name: String): ByteArray? {
    val file = legacyPrefsFile(context, name) ?: return null
    val map = parsePrefsXml(file)
    if (map.isEmpty()) {
        return null
    }
    val data = encodePrefs(map)
    db.write(XiStore.TABLE_PREFS, name, data)
    if (db.flushSync()) {
        file.delete()
    }
    return data
}

internal fun parsePrefsXml(file: File): LinkedHashMap<String, Any> {
    val map = LinkedHashMap<String, Any>()
    val parser = Xml.newPullParser()
    parser.setInput(file.inputStream(), null)
    var currentSet: String? = null
    val setItems = LinkedHashSet<String>()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG) {
            val name = parser.getAttributeValue(null, "name")
            when (parser.name) {
                "string" -> {
                    val text = parser.nextText()
                    if (currentSet != null) {
                        setItems.add(text)
                    } else if (name != null) {
                        map[name] = text
                    }
                }
                "int" -> if (name != null) map[name] = parser.getAttributeValue(null, "value")?.toIntOrNull() ?: 0
                "long" -> if (name != null) map[name] = parser.getAttributeValue(null, "value")?.toLongOrNull() ?: 0L
                "float" -> if (name != null) map[name] = parser.getAttributeValue(null, "value")?.toFloatOrNull() ?: 0f
                "boolean" -> if (name != null) map[name] = parser.getAttributeValue(null, "value") == "true"
                "set" -> {
                    currentSet = name
                    setItems.clear()
                }
            }
        } else if (event == XmlPullParser.END_TAG && parser.name == "set") {
            if (currentSet != null) {
                map[currentSet] = LinkedHashSet(setItems)
            }
            currentSet = null
        }
        event = parser.next()
    }
    return map
}

internal fun encodePrefs(map: Map<String, Any?>): ByteArray {
    val w = XiWriter()
    w.int(map.size)
    for ((key, value) in map) {
        w.string(key)
        when (value) {
            is String -> w.int(TYPE_STRING).string(value)
            is Int -> w.int(TYPE_INT).int(value)
            is Long -> w.int(TYPE_LONG).long(value)
            is Float -> w.int(TYPE_FLOAT).float(value)
            is Boolean -> w.int(TYPE_BOOLEAN).bool(value)
            is Set<*> -> {
                w.int(TYPE_STRING_SET)
                val items = value.map { it.toString() }
                w.int(items.size)
                for (item in items) {
                    w.string(item)
                }
            }
            else -> w.int(TYPE_STRING).string(value.toString())
        }
    }
    return w.bytes()
}

internal fun decodePrefs(data: ByteArray): LinkedHashMap<String, Any> {
    val r = XiReader(data)
    val count = r.int()
    val map = LinkedHashMap<String, Any>(count * 2)
    repeat(count) {
        val key = r.string() ?: return@repeat
        when (r.int()) {
            TYPE_STRING -> map[key] = r.string() ?: ""
            TYPE_INT -> map[key] = r.int()
            TYPE_LONG -> map[key] = r.long()
            TYPE_FLOAT -> map[key] = r.float()
            TYPE_BOOLEAN -> map[key] = r.bool()
            TYPE_STRING_SET -> {
                val n = r.int()
                val set = LinkedHashSet<String>(n * 2)
                repeat(n) {
                    r.string()?.let { set.add(it) }
                }
                map[key] = set
            }
            else -> {}
        }
    }
    return map
}

private class XiSharedPreferences(private val context: Context, private val name: String) :
    SharedPreferences {

    private val lock = Any()
    private val listeners = CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()
    private var loaded = false
    private var map = LinkedHashMap<String, Any>()

    private fun ensureLoaded() {
        if (loaded) {
            return
        }
        loaded = true
        try {
            val db = AppDatabase.get(context)
            var data = db.read(XiStore.TABLE_PREFS, name)
            if (data == null) {
                data = importLegacyPrefsXml(context, db, name)
            }
            if (data != null) {
                map = decodePrefs(data)
            }
        } catch (_: Exception) {
            map = LinkedHashMap()
        }
    }

    private fun persistLocked() {
        val db = AppDatabase.get(context)
        if (map.isEmpty()) {
            db.delete(XiStore.TABLE_PREFS, name)
        } else {
            db.write(XiStore.TABLE_PREFS, name, encodePrefs(map))
        }
    }

    override fun getAll(): MutableMap<String, *> = synchronized(lock) {
        ensureLoaded()
        LinkedHashMap(map)
    }

    override fun getString(key: String?, defValue: String?): String? = synchronized(lock) {
        ensureLoaded()
        map[key] as? String ?: defValue
    }

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        synchronized(lock) {
            ensureLoaded()
            (map[key] as? Set<String>)?.let { LinkedHashSet(it) } ?: defValues
        }

    override fun getInt(key: String?, defValue: Int): Int = synchronized(lock) {
        ensureLoaded()
        map[key] as? Int ?: defValue
    }

    override fun getLong(key: String?, defValue: Long): Long = synchronized(lock) {
        ensureLoaded()
        map[key] as? Long ?: defValue
    }

    override fun getFloat(key: String?, defValue: Float): Float = synchronized(lock) {
        ensureLoaded()
        map[key] as? Float ?: defValue
    }

    override fun getBoolean(key: String?, defValue: Boolean): Boolean = synchronized(lock) {
        ensureLoaded()
        map[key] as? Boolean ?: defValue
    }

    override fun contains(key: String?): Boolean = synchronized(lock) {
        ensureLoaded()
        map.containsKey(key)
    }

    override fun edit(): SharedPreferences.Editor = XiEditor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        listeners.add(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        listeners.remove(listener)
    }

    private fun commitEditor(editor: XiEditor): Boolean {
        val changed: List<String?>
        synchronized(lock) {
            ensureLoaded()
            changed = editor.applyTo(map)
            persistLocked()
        }
        for (key in changed) {
            for (listener in listeners) {
                listener.onSharedPreferenceChanged(this, key)
            }
        }
        return true
    }

    private inner class XiEditor : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private var clearPending = false

        override fun putString(key: String, value: String?) = also { pending[key] = value }

        override fun putStringSet(key: String, values: MutableSet<String>?) = also {
            pending[key] = values?.let { LinkedHashSet(it) }
        }

        override fun putInt(key: String, value: Int) = also { pending[key] = value }

        override fun putLong(key: String, value: Long) = also { pending[key] = value }

        override fun putFloat(key: String, value: Float) = also { pending[key] = value }

        override fun putBoolean(key: String, value: Boolean) = also { pending[key] = value }

        override fun remove(key: String) = also { pending[key] = this }

        override fun clear() = also { clearPending = true }

        override fun commit(): Boolean = commitEditor(this)

        override fun apply() {
            commitEditor(this)
        }

        fun applyTo(target: LinkedHashMap<String, Any>): List<String?> {
            val changed = ArrayList<String?>()
            if (clearPending && target.isNotEmpty()) {
                target.clear()
                changed.add(null)
            }
            for ((key, value) in pending) {
                val previous = if (target.containsKey(key)) target[key] else null
                if (value === this) {
                    target.remove(key)
                } else if (value == null) {
                    target.remove(key)
                } else {
                    target[key] = value!!
                }
                if (previous != target[key]) {
                    changed.add(key)
                }
            }
            return changed
        }
    }
}
