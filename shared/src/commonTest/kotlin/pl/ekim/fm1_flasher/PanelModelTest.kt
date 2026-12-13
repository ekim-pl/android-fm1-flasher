package pl.ekim.fm1_flasher

import kotlin.test.*

class PanelModelTest {
    @Test fun remoteNeedsCompatibleProfile() {
        val home = ControlId(PanelKind.BUTTON, 8)
        val model = InstrumentModel.FM1
        val target = PanelTarget(model, "016")
        assertFalse(PanelCapabilities(target).allows(home))
        assertFalse(PanelCapabilities(target, image = true).allows(home))
        assertFalse(PanelCapabilities(target, leds = true).allows(home))
        val profile = PanelCapabilities(PanelTarget(model), remoteProfile = model)
        assertTrue(profile.allows(home))
        assertFalse(profile.allows(ControlId(PanelKind.KEY, 27)))
        for (smk in InstrumentModel.entries - model)
            assertFalse(profile.copy(target = PanelTarget(smk)).allows(home))
    }
}
