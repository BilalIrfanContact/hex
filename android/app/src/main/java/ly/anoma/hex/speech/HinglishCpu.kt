package ly.anoma.hex.speech

import java.io.File

/** Whether this phone's processor can run libhexhinglish.so, which is built for armv8.2-a with dot product and
 * half-precision instructions (CMakeLists.txt): running it without them would crash. Asked before [Hinglish] is touched;
 * without them Labs doesn't offer Hinglish dictation. */
internal val hinglishSupported: Boolean by lazy {
    runCatching { runsHinglish(File("/proc/cpuinfo").readText()) }.getOrDefault(false)
}

/** [cpuInfo] is /proc/cpuinfo: every core it lists must have all of the features the library is built with. */
internal fun runsHinglish(cpuInfo: String): Boolean {
    val cores = cpuInfo.lines().filter { it.startsWith("Features") }.map { it.substringAfter(':').trim().split(' ') }
    return cores.isNotEmpty() && cores.all { it.containsAll(listOf("atomics", "asimdrdm", "fphp", "asimdhp", "asimddp")) }
}
