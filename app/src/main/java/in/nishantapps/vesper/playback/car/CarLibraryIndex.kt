package `in`.nishantapps.vesper.playback.car

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.playlists.NativePlaylist
import java.util.Locale

internal const val CAR_ROOT="car:root"
internal const val CAR_SONGS="car:songs"
internal const val CAR_LIKED="car:liked"
internal const val CAR_RECENT="car:recent"
internal const val CAR_PLAYLISTS="car:playlists"
private const val CAR_SEARCH="car:search"
internal const val CAR_GROUP_SIZE=150
internal const val CAR_SEARCH_LIMIT=100

internal data class CarGroup(val id:String,val songs:List<Record>,val playlist:Record?=null)
internal data class CarEntry(val group:CarGroup,val song:Record) {
    val mediaId get()=group.id+"/"+song.id
}

/** The index contains only locally available tracks. Remote references can
 * match existing saved copies; they never cause a remote media lookup. */
internal class CarLibraryIndex(
    records:List<Record>, liked:Set<String>, recentIds:List<String>,
    playlists:List<NativePlaylist>, private val savedCopies:Map<String,String>
) {
    private val songs=records.filter { r ->
        r.source==Source.LOCAL && !r.isDemo && r.id.startsWith("local-") &&
            '/' !in r.id && r.tracks.singleOrNull()?.let { t ->
                t.id==r.id && !t.isRemoteTrack &&
                    (t.uri.startsWith("content://") || t.uri.startsWith("file://"))
            }==true
    }.distinctBy { it.id }.sortedWith(compareBy<Record>{it.title.lowercase(Locale.ROOT)}
        .thenBy { it.artist.lowercase(Locale.ROOT) }.thenBy { it.id })
    private val byId=songs.associateBy{it.id}
    private fun local(id:String):Record? = byId[id] ?: savedCopies[id]?.let(byId::get)
        ?: savedCopies[if(id.startsWith("yt-track-")) "yt-song-"+id.removePrefix("yt-track-") else id]?.let(byId::get)
    private fun resolve(ids:Iterable<String>)=ids.mapNotNull(::local).distinctBy{it.id}
    private val roots=mapOf(CAR_SONGS to CarGroup(CAR_SONGS,songs),
        CAR_LIKED to CarGroup(CAR_LIKED,resolve(liked).sortedBy{it.title.lowercase(Locale.ROOT)}),
        CAR_RECENT to CarGroup(CAR_RECENT,resolve(recentIds)))
    val playlistGroups=playlists.mapNotNull { p ->
        val entries=resolve(p.tracks.map{it.id}).take(CAR_GROUP_SIZE)
        if(entries.isEmpty())null else CarGroup("car:playlist:"+p.id,entries,
            p.asRecord(entries).copy(tracks=entries.map{it.tracks.single().withQueueOrigin(it)}))
    }
    private val pages=roots.values.flatMap { group ->
        if(group.songs.size<=CAR_GROUP_SIZE) emptyList()
        else group.songs.chunked(CAR_GROUP_SIZE).mapIndexed { i,chunk ->
            CarGroup(group.id+":"+i,chunk)
        }
    }
    private val groups=(roots.values+playlistGroups+pages).associateBy{it.id}
    fun group(id:String)=groups[id]
    fun subgroups(id:String)=pages.filter{it.id.startsWith(id+":")}
    fun entries(group:CarGroup)=group.songs.map{CarEntry(group,it)}
    fun entry(id:String):CarEntry? {
        val groupId=id.substringBeforeLast('/',"")
        if(groupId.isEmpty())return null
        val songId=id.substringAfterLast('/')
        if(groupId==CAR_SEARCH)return byId[songId]?.let{CarEntry(CarGroup(CAR_SEARCH,listOf(it)),it)}
        val group=groups[groupId] ?: return null
        return group.songs.firstOrNull{it.id==songId}?.let{CarEntry(group,it)}
    }
    fun search(query:String):List<CarEntry> {
        val terms=query.trim().take(256).split(Regex("\\s+")).filter{it.isNotBlank()}
        val matched=if(terms.isEmpty()) (roots.getValue(CAR_RECENT).songs+songs).distinctBy{it.id}
        else songs.filter { song ->
            val text=song.title+" "+song.artist
            terms.all{text.contains(it,ignoreCase=true)}
        }
        return matched.take(CAR_SEARCH_LIMIT).map{CarEntry(CarGroup(CAR_SEARCH,listOf(it)),it)}
    }
}

/** Long arithmetic keeps hostile or legacy unbounded page requests safe. */
internal fun <T> carPage(items:List<T>,page:Int,pageSize:Int):List<T> {
    if(page<0 || pageSize<=0)return emptyList()
    val start=page.toLong()*pageSize
    if(start>=items.size)return emptyList()
    return items.subList(start.toInt(),minOf(start+pageSize,items.size.toLong()).toInt())
}
