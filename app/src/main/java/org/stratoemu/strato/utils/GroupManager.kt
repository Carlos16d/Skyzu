package org.stratoemu.strato.utils

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Persistência local de Grupos de Jogos estilo Nintendo Switch 2.
 */
object GroupManager {
    private const val PREFS = "skyzu_console_prefs"
    private const val KEY_GROUPS = "game_groups_json"

    data class GameGroup(
        val id: String,
        val name: String,
        val gameKeys: List<String>
    )

    fun getGroups(context: Context): MutableList<GameGroup> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_GROUPS, null)
            ?: return mutableListOf()
        val list = mutableListOf<GameGroup>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val keysArr = o.optJSONArray("gameKeys") ?: JSONArray()
                val keys = mutableListOf<String>()
                for (j in 0 until keysArr.length()) {
                    val k = keysArr.optString(j)
                    if (k.isNotBlank()) keys += k
                }
                list += GameGroup(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name", "Grupo ${i + 1}"),
                    gameKeys = keys
                )
            }
        } catch (_: Exception) {}
        return list
    }

    private fun save(context: Context, list: List<GameGroup>) {
        val arr = JSONArray()
        list.forEach { g ->
            arr.put(JSONObject().apply {
                put("id", g.id)
                put("name", g.name)
                put("gameKeys", JSONArray(g.gameKeys))
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_GROUPS, arr.toString())
            .apply()
    }

    fun createGroup(context: Context, name: String, gameKeys: List<String>): GameGroup {
        val list = getGroups(context)
        val group = GameGroup(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Grupo ${list.size + 1}" },
            gameKeys = gameKeys.distinct().take(200)
        )
        list += group
        save(context, list)
        return group
    }

    fun updateGroup(context: Context, id: String, name: String, gameKeys: List<String>) {
        val list = getGroups(context).map { g ->
            if (g.id == id) g.copy(name = name.ifBlank { g.name }, gameKeys = gameKeys.distinct().take(200))
            else g
        }
        save(context, list)
    }

    fun deleteGroup(context: Context, id: String) {
        save(context, getGroups(context).filterNot { it.id == id })
    }
}
