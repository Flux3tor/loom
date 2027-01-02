package xyz.flux3tor.loom.networking

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type
import java.util.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val PREFS_NAME = "xyz.flux3tor.loom.clipboard_history"
private const val KEY_ENABLED = "clipboard_history_enabled"
private const val KEY_ITEMS = "clipboard_history_items"
private const val MAX_ITEMS = 50

data class ClipboardItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

class ClipboardHistoryManager private constructor(
    private val context: Context,
    private val gson: Gson = Gson()
) {

    companion object {
        @Volatile private var instance: ClipboardHistoryManager? = null

        fun get(context: Context): ClipboardHistoryManager {
            return instance ?: synchronized(ClipboardHistoryManager::class.java) {
                instance ?: ClipboardHistoryManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private var _items: MutableList<ClipboardItem> = mutableListOf()
    private var _enabled: Boolean = false

    private val _itemsFlow = MutableStateFlow<List<ClipboardItem>>(emptyList())
    val itemsFlow = _itemsFlow.asStateFlow()

    init {
        synchronized(lock) { loadLocked(); _itemsFlow.value = _items.toList() }
    }

    val isEnabled: Boolean
        get() = synchronized(lock) { _enabled }

    fun setEnabled(enabled: Boolean) {
        synchronized(lock) {
            _enabled = enabled
            prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        }
    }

    val items: List<ClipboardItem>
        get() = synchronized(lock) { _items.toList() }

    fun add(text: String) {
        if (text.isEmpty()) return

        synchronized(lock) {
            if (!_enabled) return
            _items.removeAll { it.text == text }
            _items.add(0, ClipboardItem(text = text))
            if (_items.size > MAX_ITEMS) {
                _items = _items.take(MAX_ITEMS).toMutableList()
            }
            persistItemsLocked()
        }
    }

    fun copy(item: ClipboardItem) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("loom", item.text))
    }

    fun delete(item: ClipboardItem) {
        synchronized(lock) {
            _items.removeAll { it.id == item.id }
            persistItemsLocked()
        }
    }

    fun clearAll() {
        synchronized(lock) {
            _items.clear()
            persistItemsLocked()
        }
    }

    private fun loadLocked() {
        _enabled = prefs.getBoolean(KEY_ENABLED, false)
        val json = prefs.getString(KEY_ITEMS, null)
        if (json.isNullOrBlank()) {
            _items = mutableListOf()
            return
        }
        val listType: Type = object : TypeToken<List<ClipboardItem>>() {}.type
        val deserialized: Any? = runCatching { gson.fromJson<List<ClipboardItem>>(json, listType) }.getOrNull()
        _items = (deserialized as? List<ClipboardItem> ?: emptyList()).toMutableList()
    }

    private fun persistItemsLocked() {
        _itemsFlow.value = _items.toList()
        val json = gson.toJson(_items)
        prefs.edit().putString(KEY_ITEMS, json).apply()
    }
}
