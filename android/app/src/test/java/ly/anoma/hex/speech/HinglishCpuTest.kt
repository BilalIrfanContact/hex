package ly.anoma.hex.speech

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HinglishCpuTest {
    private val modern = "processor\t: 0\nFeatures\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp\n"
    private val old = "processor\t: 1\nFeatures\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 cpuid\n"

    @Test fun onlyAPhoneWhoseEveryCoreHasTheInstructionsRunsTheHinglishModel() {
        assertTrue(runsHinglish(modern + modern))
        assertFalse(runsHinglish(modern + old))
        assertFalse(runsHinglish(modern.replace(" asimddp", "")))
        assertFalse(runsHinglish(modern.replace(" asimdhp", "")))
        assertFalse("nothing readable", runsHinglish(""))
    }
}
