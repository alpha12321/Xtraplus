package com.github.andreyasadchy.xtra.repository

internal data class Mark(val time: Long, val ms: Long)
internal object ResumeFile {
    fun empty(id: String) = "XtraPlus-v1 $id\n"
    fun decode(text: String,id: String): MutableMap<Long,Mark> {
        require(text.startsWith(empty(id)) && text.endsWith("\n"))
        val result = mutableMapOf<Long,Mark>()
        text.lineSequence().drop(1).filter { it.isNotEmpty() }.forEach {
            val fields = it.split(' ')
            require(fields.size==3)
            val (video,time,ms) = fields.map(String::toLong)
            require(video>0 && time>=0 && ms>=-1)
            result[video] = Mark(time,ms)
        }
        return result
    }
    fun merge(remote: Map<Long,Mark>,local: Map<Long,Mark>): Map<Long,Mark> {
        val out = remote.toMutableMap()
        local.forEach { (k,v) -> if (v.time >= (out[k]?.time ?: -1L)) out[k]=v }
        return out
    }
    fun encode(id: String,rows: Map<Long,Mark>) = buildString {
        append(empty(id))
        rows.toSortedMap().forEach { (video,m) -> append("$video ${m.time} ${m.ms}\n") }
    }
}
