package id.apu.musecontrol.rebuild

import id.apu.musecontrol.rebuild.ui.effectSupportLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class PrototypeScreenTest {
    @Test
    fun api33UsesBlurAndLens() {
        assertEquals(
            "API 33: blur + lens/refraksi Kyant0 aktif.",
            effectSupportLabel(33)
        )
    }

    @Test
    fun api31UsesBlurWithoutLens() {
        assertEquals(
            "API 31: blur aktif, lens/refraksi belum tersedia.",
            effectSupportLabel(31)
        )
    }

    @Test
    fun api29UsesReadableFallback() {
        assertEquals(
            "API 29: fallback terbaca tanpa efek backdrop.",
            effectSupportLabel(29)
        )
    }
}
