package com.starreader.app.data.starbeat

import org.json.JSONArray

internal data class Attempt(val score:Int,val accuracy:Double,val maxCombo:Int,val grade:String,val date:Long) {
    companion object {
        fun write(rows:List<Attempt>):String {
            val array=JSONArray()
            rows.sortedWith(compareByDescending<Attempt>{ it.score }.thenByDescending { it.accuracy }.thenBy { it.date })
                .take(20).forEach {
                    array.put(JSONArray().put(it.score).put(it.accuracy).put(it.maxCombo).put(it.grade).put(it.date))
                }
            return array.toString()
        }
        fun read(raw:String?):List<Attempt> = runCatching {
            val rows=JSONArray(raw ?: "[]")
            List(rows.length().coerceAtMost(20)) { i ->
                val row=rows.getJSONArray(i)
                Attempt(row.getInt(0),row.getDouble(1),row.getInt(2),row.getString(3),row.getLong(4))
            }
        }.getOrDefault(emptyList())
    }
}
