import com.github.andreyasadchy.xtra.util.newerRelease
import com.github.andreyasadchy.xtra.repository.*
fun main() {
    val installed = "2.63.3"
    listOf("XtraPlus-2.63.4-release.apk","XtraPlus-2.63.10.apk","XtraPlus-3.0.0.apk").forEach { check(newerRelease(it, installed)) }
    listOf("XtraPlus-2.62.3-release.apk","XtraPlus-2.63.3-release.apk","XtraPlus-2.63.4-debug.apk","XtraPlus-2.63.4.apk.zip","Xtra-3.0.0.apk").forEach { check(!newerRelease(it, installed)) }
    check(newerRelease("XtraPlus-1.0.1-release.apk", "1.0.0"))
    check(!newerRelease("XtraPlus-1.0.0-release.apk", "1.0.0"))
    check(!newerRelease("XtraPlus-1.0.1-release.apk", "2.63.10"))
    val a = mapOf(1L to Mark(100,800), 2L to Mark(90,220))
    val b = mapOf(1L to Mark(150,500), 3L to Mark(110,300),2L to Mark(120,-1))
    val merged = ResumeFile.merge(a,b)
    check(merged == ResumeFile.merge(b,a) && merged == b)
    val data = ResumeFile.encode("23",merged)
    check(ResumeFile.decode(data,"23")==merged)
    check(runCatching { ResumeFile.decode(data,"22") }.isFailure)
    check(runCatching { ResumeFile.decode("unrelated file","23") }.isFailure)
    check(runCatching { ResumeFile.decode(data.dropLast(1),"23") }.isFailure)
    println("PASS release versions, sync merge, rewind, deletion, round-trip, account mismatch and malformed files")
}
