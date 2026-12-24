package `in`.nishantapps.vesper.playback.video

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select

/** Return the first independently verified result, not the first completed failure.
 * Losing probes are cancelled and their resources are released before returning. */
internal suspend fun <T,R:Any> firstVerifiedCandidate(candidates:List<T>,
    verify:suspend (T)->R?):R?=coroutineScope {
    val pending=candidates.take(2).map{candidate->async{verify(candidate)}}.toMutableList()
    try {
        while(pending.isNotEmpty()) {
            val (completed,result)=select<Pair<Deferred<R?>,R?>> {
                pending.forEach{task->task.onAwait{task to it}}
            }
            pending.remove(completed)
            if(result!=null)return@coroutineScope result
        }
        null
    } finally {pending.forEach{it.cancel()}}
}
