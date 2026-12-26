package `in`.nishantapps.vesper.playback.audio

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ParametricEqTest {
    private val shape=ParametricEq(true,listOf(1200,250,1000,4000,12000),listOf(500,100,100,100,100))
    private val config=AudioPreferences(equalizer=true,bands=listOf(-6,0,0,0,0),parametric=shape)
    @Test fun centerResponseMatchesGainAndDsp() {
        assertEquals(-6.0,eqResponseDb(config,1200.0,48000),.0001)
        val dsp=PcmToneEngine(48000,1,config)
        var input=0.0;var output=0.0
        repeat(48000) { i->
            val sample=(sin(2*PI*i*1200/48000)*10000).roundToInt().toShort()
            val result=dsp.sample(sample)
            if(i>24000){input+=sample.toDouble()*sample;output+=result.toDouble()*result}
        }
        assertEquals(eqResponseDb(config,1200.0,48000),10*log10(output/input),.01)
    }
    @Test fun bandwidthChangesOffCenterResponse() {
        val narrow=eqResponseDb(config,700.0,48000)
        val wide=eqResponseDb(config.copy(parametric=shape.copy(qHundredths=listOf(30,100,100,100,100))),700.0,48000)
        assertTrue(narrow>wide)
        assertTrue(narrow>-.6)
    }
    @Test fun disabledAndUnsupportedBandsAreFlat() {
        assertEquals(0.0,eqResponseDb(config.copy(equalizer=false),1200.0,48000),.0001)
        val unsupported=config.copy(parametric=shape.copy(frequencies=listOf(20000,250,1000,4000,12000)))
        assertEquals(0.0,eqResponseDb(unsupported,1000.0,16000),.0001)
        assertTrue(PcmToneEngine(16000,1,unsupported).canBypass)
    }
    @Test fun preampAttenuatesAndCodecRejectsMalformed() {
        val dsp=PcmToneEngine(48000,1,AudioPreferences(equalizer=true,parametric=shape.copy(preampDb=-6)))
        assertEquals(5012.0,dsp.sample(10000).toDouble(),2.0)
        assertEquals(shape,ParametricEq.decode(shape.encode()))
        assertEquals(ParametricEq(),ParametricEq.decode(null))
        assertNull(ParametricEq.decode("1;0,250,1000,4000,12000;100,100,100,100,100;0"))
        assertNull(ParametricEq.decode(shape.encode().dropLast(1)+"6"))
    }
}
