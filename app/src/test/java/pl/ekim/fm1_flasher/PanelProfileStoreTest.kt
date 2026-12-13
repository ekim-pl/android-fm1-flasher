package pl.ekim.fm1_flasher

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PanelProfileStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val map = mapOf(ControlId(PanelKind.ENCODER,0) to PanelBinding(MidiType.CC,16,74,10,120))
    private val keys = PanelMidiProfile(InstrumentModel.SMK37_PRO,"FRASIL","3.5","Jam",map)

    @Test fun modelFirmwareAndVersionIsolateProfiles() = runBlocking {
        val store = PanelProfileStore(temp.root)
        val others = listOf(keys.copy(model=InstrumentModel.SMK37_ELITE),keys.copy(version="3.6"),keys.copy(firmware="OPEN"))
        (others + keys).forEach { assertTrue(store.save(it)) }
        assertEquals((others+keys).toSet(),PanelProfileStore(temp.root).load().toSet())
        assertTrue(store.delete(keys))
        assertEquals(others.toSet(),store.load().toSet())
    }

    @Test fun abortedReplacementKeepsPriorProfileAndCorruptionNeverActivates() = runBlocking {
        val store = PanelProfileStore(temp.root)
        assertTrue(store.save(keys))
        val broken = PanelProfileStore(temp.root) { _,_ -> throw IOException("interrupt") }
        assertFalse(broken.save(keys.copy(bindings=emptyMap())))
        assertEquals(listOf(keys),store.load())
        temp.root.listFiles()!!.single().writeText("{bad")
        assertTrue(store.load().isEmpty())
    }
}
