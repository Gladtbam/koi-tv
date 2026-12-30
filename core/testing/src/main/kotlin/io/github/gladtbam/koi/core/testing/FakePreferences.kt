package io.github.gladtbam.koi.core.testing

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences

/**
 * 只有 SharedPreferences 的 Context：[files] 是各个文件里存着的值，写进去的也在这里看。
 *
 * 用它的模块要开 `testOptions.unitTests.isReturnDefaultValues`。
 */
class PreferencesContext(val files: MutableMap<String, MutableMap<String, Any>> = mutableMapOf()) :
    ContextWrapper(null) {

    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        FakePreferences(files.getOrPut(name) { mutableMapOf() })
}

private class FakePreferences(private val values: MutableMap<String, Any>) : SharedPreferences {

    override fun getAll(): Map<String, *> = values.toMap()
    override fun contains(key: String): Boolean = key in values

    // 和系统的一样：存的类型和读的对不上时抛 ClassCastException
    override fun getString(key: String, defValue: String?): String? = values[key]?.let { it as String } ?: defValue
    override fun getInt(key: String, defValue: Int): Int = values[key]?.let { it as Int } ?: defValue
    override fun getLong(key: String, defValue: Long): Long = values[key]?.let { it as Long } ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = values[key]?.let { it as Float } ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key]?.let { it as Boolean } ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        values[key]?.let { it as Set<String> } ?: defValues

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    private inner class Editor : SharedPreferences.Editor {
        private val changes = mutableListOf<() -> Unit>()

        private fun set(key: String, value: Any?) = apply {
            changes += { if (value == null) values.remove(key) else values[key] = value }
        }

        override fun putString(key: String, value: String?) = set(key, value)
        override fun putStringSet(key: String, values: Set<String>?) = set(key, values)
        override fun putInt(key: String, value: Int) = set(key, value)
        override fun putLong(key: String, value: Long) = set(key, value)
        override fun putFloat(key: String, value: Float) = set(key, value)
        override fun putBoolean(key: String, value: Boolean) = set(key, value)
        override fun remove(key: String) = set(key, null)
        override fun clear() = apply { changes.add(0) { values.clear() } }

        override fun commit(): Boolean {
            changes.forEach { it() }
            return true
        }

        override fun apply() {
            commit()
        }
    }
}
