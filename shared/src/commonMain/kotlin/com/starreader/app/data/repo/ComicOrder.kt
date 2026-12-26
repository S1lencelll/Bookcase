package com.starreader.app.data.repo

internal object ComicOrder : Comparator<String> {
    private val digits = Regex("[0-9]+")
    override fun compare(a: String, b: String): Int {
        val x = a.lowercase()
        val y = b.lowercase()
        var i = 0
        var j = 0
        while (i < x.length && j < y.length) {
            val p = digits.matchAt(x, i)
            val q = digits.matchAt(y, j)
            if (p != null && q != null) {
                val m = p.value.trimStart('0')
                val n = q.value.trimStart('0')
                if (m.length != n.length) return m.length.compareTo(n.length)
                if (m != n) return m.compareTo(n)
                i += p.value.length
                j += q.value.length
            } else {
                if (x[i] != y[j]) return x[i].compareTo(y[j])
                i++; j++
            }
        }
        return (x.length-i).compareTo(y.length-j).takeIf { it != 0 } ?: a.compareTo(b)
    }
}
