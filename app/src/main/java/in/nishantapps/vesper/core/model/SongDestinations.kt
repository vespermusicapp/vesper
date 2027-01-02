package `in`.nishantapps.vesper.core.model

import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import org.json.JSONObject
import org.json.JSONArray

typealias SongDestination = vesper.compose.model.SdkDestination
typealias SongDestinations = vesper.compose.model.SdkDestinations
internal fun validDestination(id:String,kind:YouTubeKind) = vesper.compose.model.validDestination(id,kind)
internal fun Record.destination():SongDestination? {
    val kind=remoteKind ?: return null
    val id=remoteId ?: return null
    return if(validDestination(id,kind))SongDestination(id,title,kind,remoteParams) else null
}
internal fun Track.destinationsIn(record:Record):SongDestinations {
    if(!isRemoteTrack)return SongDestinations()
    val o=origin
    val parent=record.destination().takeIf { o==null || o.id==record.id }
    val originDestination=if(o?.kind!=null && o.remoteId!=null && validDestination(o.remoteId,o.kind))
        SongDestination(o.remoteId,o.title,o.kind,o.params) else null
    val candidates=listOfNotNull(originDestination,parent)
    return destinations.merge(SongDestinations(candidates.firstOrNull{it.kind==YouTubeKind.ALBUM},
        candidates.filter{it.kind==YouTubeKind.ARTIST}))
}
