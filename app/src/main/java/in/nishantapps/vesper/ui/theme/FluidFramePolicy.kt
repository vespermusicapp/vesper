package `in`.nishantapps.vesper.ui.theme

internal const val FLUID_CHECKPOINT_INTERVAL_NS=30_000_000_000L

/** A stable new palette is saved once; moving fields are checkpointed sparingly. */
internal fun shouldCheckpointFluid(now:Long,lastSaved:Long,keyChanged:Boolean,transitioning:Boolean):Boolean =
    !transitioning && (keyChanged || now-lastSaved>=FLUID_CHECKPOINT_INTERVAL_NS)

/** Reduce competing work during touch and keep palette transitions responsive. */
internal fun fluidFrameIntervalMs(interacting:Boolean,playing:Boolean,
    powerSave:Boolean=false,thermalStatus:Int=0,workMs:Float=0f):Long {
    // Android thermal levels: 3=SEVERE, 4=CRITICAL. No polling when idle.
    val normal=if(interacting)100L else if(playing)40L else 50L
    val power=if(powerSave)66L else 0L
    val thermal=when {
        thermalStatus>=4 -> 100L
        thermalStatus>=3 -> 83L
        else -> 0L
    }
    val load=when {
        workMs>=30f -> 83L
        workMs>=18f -> 66L
        workMs>=12f -> 50L
        else -> 0L
    }
    return maxOf(normal,power,thermal,load)
}

internal fun shouldRenderFluid(hasField:Boolean,changed:Boolean,transitioning:Boolean,
    reduced:Boolean,playing:Boolean):Boolean =
    hasField && (changed || transitioning || (!reduced && playing))
