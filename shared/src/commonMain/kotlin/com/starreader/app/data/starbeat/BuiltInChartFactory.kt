package com.starreader.app.data.starbeat

internal object BuiltInChartFactory {
    val difficulties = listOf("EZ", "NM", "HD")
    private val patterns = arrayOf(
        intArrayOf(0, 1, 2, 3, 2, 1, 3, 0),
        intArrayOf(1, 3, 0, 2, 3, 1, 2, 0),
        intArrayOf(0, 2, 1, 3, 0, 1, 2, 3)
    )

    fun tutorial(audio: String) = Song("dawn", "微光序曲", "StarBeat  ·  入门练习",
        difficulties.mapIndexed { level, name ->
            val notes = mutableListOf<Note>()
            for (bar in 1..18) {
                val pattern = patterns[(bar - 1) / 4 % 3]
                for (step in 0..7) {
                    if (step % 2 == 1 && (level == 0 || bar < 3 || level == 1 && bar % 2 == 1)) continue
                    val ms = bar * 2000 + step * 250
                    val lane = pattern[if (level == 0) (bar % 2) * 4 + step / 2 else step]
                    val hold = step == 6 && bar % 4 == 0
                    if (step == 7 && bar % 4 == 0) continue
                    notes += Note(ms, lane, if (hold) ms + 450 else ms)
                    if (level > 0 && step == 0 && bar % (if (level == 2) 2 else 4) == 0)
                        notes += Note(ms, (lane + 2) % 4)
                    if (level == 2 && bar in 9..16 && step in 2..4)
                        notes += Note(ms + 125, (lane + 2) % 4)
                }
            }
            Chart(name, 120, notes, audio)
        })
}
