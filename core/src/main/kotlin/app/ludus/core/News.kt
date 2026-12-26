package app.ludus.core

/** What changed in one version. */
data class News(val build: Int, val lines: List<String>) {
    companion object {
        /** Reads a list where each version is its number in square brackets, with a line for each change under it. */
        fun read(lines: Sequence<String>): List<News> {
            val all = LinkedHashMap<Int, MutableList<String>>()
            var into: MutableList<String>? = null
            for (line in lines.map { it.trim() }) {
                if (line.isEmpty() || line.startsWith("#")) continue
                val build = line.takeIf { it.startsWith("[") && it.endsWith("]") }?.drop(1)?.dropLast(1)?.toIntOrNull()
                if (build != null) into = all.getOrPut(build) { ArrayList() } else into?.add(line)
            }
            return all.map { (build, changes) -> News(build, changes) }.filter { it.lines.isNotEmpty() }.sortedByDescending { it.build }
        }

        /** What somebody hasn't been told yet, if they last read about version [read] and now have [mine]. */
        fun since(all: List<News>, read: Int, mine: Int) = all.filter { it.build in read + 1..mine }
    }
}
