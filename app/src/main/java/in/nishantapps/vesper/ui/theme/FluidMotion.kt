package `in`.nishantapps.vesper.ui.theme

import kotlin.math.exp

/** Bounded screen-space motion relative to the device's comfortable resting angle. */
internal class FluidMotion {
    var x = 0f; private set
    var y = 0f; private set
    private var gravityX = 0f
    private var gravityY = 0f
    private var restX = 0f
    private var restY = 0f
    private var initialized = false

    fun reset() { initialized=false; x=0f; y=0f }

    fun sample(rawX: Float, rawY: Float, dt: Float, gravitySensor: Boolean) {
        if (!rawX.isFinite() || !rawY.isFinite() || !dt.isFinite()) return
        if (!initialized) {
            gravityX=rawX; gravityY=rawY
            restX=rawX; restY=rawY; initialized=true
            return
        }
        val step=dt.coerceIn(.005f,.1f)
        val filter=if(gravitySensor) 1f else 1f-exp(-step/.32f)
        gravityX+=(rawX-gravityX)*filter
        gravityY+=(rawY-gravityY)*filter
        // Slowly settle at the new resting angle instead of pinning the fluid to an edge.
        val settle=1f-exp(-step/6f)
        restX+=(gravityX-restX)*settle
        restY+=(gravityY-restY)*settle
        val targetX=((gravityX-restX)/5f+(rawX-gravityX)*.12f).coerceIn(-1f,1f)
        val targetY=((gravityY-restY)/5f+(rawY-gravityY)*.12f).coerceIn(-1f,1f)
        val smooth=1f-exp(-step/.16f)
        x+=(targetX-x)*smooth; y+=(targetY-y)*smooth
    }
}
