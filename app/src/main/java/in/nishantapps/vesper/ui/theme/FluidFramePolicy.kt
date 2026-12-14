package `in`.nishantapps.vesper.ui.theme

internal const val FLUID_CHECKPOINT_INTERVAL_NS=30_000_000_000L

/** A stable new palette is saved once; moving fields are checkpointed sparingly. */
internal fun shouldCheckpointFluid(now:Long,lastSaved:Long,keyChanged:Boolean,transitioning:Boolean):Boolean =
    !transitioning && (keyChanged || now-lastSaved>=FLUID_CHECKPOINT_INTERVAL_NS)

/** Reduce competing work during touch and keep palette transitions responsive. */
internal fun fluidFrameIntervalMs(interacting:Boolean,playing:Boolean):Long =
    if(interacting)100L else if(playing)40L else 50L

internal fun shouldRenderFluid(hasField:Boolean,changed:Boolean,transitioning:Boolean,
    reduced:Boolean,playing:Boolean):Boolean =
    hasField && (changed || transitioning || (!reduced && playing))
