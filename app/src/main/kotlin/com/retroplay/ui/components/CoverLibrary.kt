package com.retroplay.ui.components

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import com.retroplay.domain.library.*
import com.retroplay.domain.system.GameSystem
import com.retroplay.feature.store.StoreEntry
import com.retroplay.feature.store.storeCoverModel
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object CoverLibrary {
    data class Art(val label:String,val url:String)
    private val archive = ConcurrentHashMap<String,Map<String,Art>>()
    private val jobs = ConcurrentHashMap.newKeySet<String>()
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    @Volatile private var catalog = emptyMap<String,Art>()
    private val custom = ConcurrentHashMap<String,String>()
    private val serial = ConcurrentHashMap<String,String>()
    var revision by mutableIntStateOf(0)
        private set
    var retry by mutableIntStateOf(0)
        private set
    var refresh: (() -> Unit)? = null
    /**
     * Versão por console: quando a tabela de capas de UM console termina de carregar, só as capas
     * desse console se refazem (antes, cada console carregado refazia todas as capas da tela).
     */
    private val systemRevision = mutableStateMapOf<String,Int>()
    /** Candidatos já calculados (as mesmas capas aparecem em várias telas e fileiras). */
    private data class Key(val system:String,val file:String,val title:String,val datName:String?,val basedOn:String?,
        val coverOverride:CoverType?,val thumbs:Int,val thumbName:String?)
    private class Cached(val generation:Int,val urls:List<String>)
    /** Sobe na hora (na mesma thread) a cada mudança nos dados: o cache nunca devolve capa velha. */
    private val generation = java.util.concurrent.atomic.AtomicInteger()
    private val cache = object : LinkedHashMap<Key,Cached>(256,0.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Key,Cached>?) = size > 800
    }
    fun again(){ retry++; revision++; refresh?.invoke() }
    fun publish(entries:List<StoreEntry>){
        val map = HashMap<String,Art>()
        for (entry in entries) {
            val url=entry.storeCoverModel()?.takeUnless { "/consoles/" in it } ?: continue
            val art=Art(entry.title,url)
            for (name in listOf(entry.fileName.substringBeforeLast('.'),entry.title)+entry.coverAliases) {
                val key=CoverMatch.key(name)
                if(key.isNotEmpty()) map.putIfAbsent(entry.system.value+"/"+key,art)
            }
        }
        if(map!=catalog) { catalog=map; generation.incrementAndGet(); scope.launch(Dispatchers.Main){revision++} }
    }
    fun init(context:Context) {
        val prefs=context.getSharedPreferences("covers391",0)
        var changed=false
        for ((k,v) in prefs.all) if(v is String) {
            val prior=if(k.startsWith("serial:")) serial.put(k.removePrefix("serial:"),v) else custom.put(k,v)
            if(prior!=v) changed=true
        }
        // Chamado a cada volta ao app: só refaz as capas se algo mudou de verdade.
        if(changed) { generation.incrementAndGet(); revision++ }
    }
    fun ensure(context:Context,id:String){
        if(!jobs.add(id))return
        val assets=context.applicationContext.assets
        scope.launch {
            val index=HashMap<String,Art>()
            runCatching {
                assets.open("covers/$id.tsv").bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val row=line.split('\t',limit=3)
                        if(row.size==3) {
                            val art=Art(row[1],row[2].replace("https://onzetecgames.pages.dev/assets/img/capas318/","file:///android_asset/capas318/"))
                            index[row[0]]=art
                        }
                    }
                }
            }
            if (id in setOf("psp","psx","arcade")) runCatching {
                assets.open("covers/$id.aliases").bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val alias=line.substringBefore('\t')
                        index[line.substringAfter('\t')]?.let { index.putIfAbsent(alias,it) }
                    }
                }
            }
            archive[id]=index
            generation.incrementAndGet()
            withContext(Dispatchers.Main){ systemRevision[id]=(systemRevision[id] ?: 0)+1 }
        }
    }
    private fun key(id:String,file:String)=id+"/"+file.substringBeforeLast('.').lowercase()
    fun selected(g:Game)=custom[key(g.systemId?.value.orEmpty(),g.fileName)]
    @Composable fun hasCustom(g:Game)=remember(revision,g){selected(g)!=null}
    fun save(c:Context,g:Game,url:String?){
        val k=key(g.systemId?.value.orEmpty(),g.fileName)
        val prior=if(url==null) custom.remove(k) else custom.put(k,url)
        generation.incrementAndGet()
        c.getSharedPreferences("covers391",0).edit().putString(k,url).apply()
        if(prior!=null && prior!=url && prior.startsWith(File(c.filesDir,"posters").toURI().toString()))
            scope.launch { runCatching { File(java.net.URI(prior)).delete() } }
        revision++
    }
    suspend fun inspect(c:Context,g:Game){
        val id=g.systemId?.value ?: return
        val ext=g.fileName.substringAfterLast('.').lowercase()
        if(id !in setOf("ps2","psx","psp") || ext !in setOf("iso","cso","pbp","bin","img"))return
        val k=key(id,g.fileName)
        if(serial.containsKey(k))return
        val code=withContext(Dispatchers.IO){
            runCatching {
                val uri=Uri.parse(g.uri)
                val input=if(uri.scheme=="content") {
                    val p=c.contentResolver.openFileDescriptor(uri,"r") ?: return@runCatching null
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(p)
                } else File(if(uri.scheme=="file") uri.path ?: g.uri else g.uri).inputStream()
                input.use { stream ->
                    val ch=stream.channel
                    val raw=DiscImages.Reader { offset,length ->
                        require(offset>=0 && length in 0..1048576)
                        val buf=java.nio.ByteBuffer.allocate(length)
                        ch.position(offset)
                        while(buf.hasRemaining() && ch.read(buf)>0) Unit
                        buf.array().copyOf(buf.position())
                    }
                    if(ext=="pbp")return@use DiscImages.pbpSerial(raw)
                    val reader=if(ext=="cso")DiscImages.cso(raw) ?: return@use null else raw
                    val size=if(ext=="cso")DiscImages.csoSize(raw) ?: return@use null else ch.size()
                    when(id){
                        "psx" -> DiscImages.isoSerial(reader,size)
                        "psp" -> DiscImages.pspIsoSerial(reader,size)
                        else -> DiscImages.isoSystemCnf(reader,size)?.let(DiscImages::ps2BootSerial)
                    }
                }
            }.getOrNull()
        } ?: return
        serial[k]=code
        generation.incrementAndGet()
        c.getSharedPreferences("covers391",0).edit().putString("serial:"+k,code).apply()
        revision++
    }
    fun find(id:String,query:String):List<Art>{
        val q=CoverMatch.key(query)
        if(q.length<2)return emptyList()
        return (catalog.asSequence().filter {it.key.startsWith("$id/")}.map {it.key.substringAfter('/') to it.value} +
            archive[id].orEmpty().asSequence().map {it.key to it.value})
            .filter { q in it.first }.map { it.second }.distinctBy { it.url }.take(18).toList()
    }
    fun models(id:String,file:String,title:String,g:Game?=null,s:GameSystem?=null,store:String?=null):List<String>{
        val k=key(id,file)
        val keys=listOfNotNull(file.substringBeforeLast('.'),title,g?.datName,g?.basedOn).map(CoverMatch::key).filter { it.isNotEmpty() }.distinct()
        val out=mutableListOf<String?>(custom[k])
        if(g!=null && s!=null && g.coverOverride!=null)out+=CoverUrls.url(s,g)
        out+=store
        for(name in keys)out+=catalog["$id/$name"]?.url
        if(g!=null && s!=null && CoverType.BOXART in g.availableCovers)out+=CoverUrls.url(s,g,CoverType.BOXART)
        val code=serial[k] ?: if(id in setOf("ps2","psx","psp")) DiscImages.normalizeSerial(file) else null
        if(code!=null){
            out+=CoverMatch.serialUrl(id,code)
            out+=archive[id]?.get(CoverMatch.key(code))?.url
        }
        for(name in keys)out+=archive[id]?.get(name)?.url
        if(g!=null && s!=null)for(t in g.availableCovers)out+=CoverUrls.url(s,g,t)
        val candidates=CoverMatch.alternatives(out)
        val mirrors=candidates.mapNotNull { url ->
            if(url.startsWith("https://raw.githubusercontent.com/libretro-thumbnails/") && "/master/" in url)
                url.replace("raw.githubusercontent.com/","cdn.jsdelivr.net/gh/").replace("/master/","@master/")
            else null
        }
        return candidates+mirrors
    }
    @Composable fun list(s:GameSystem,g:Game):List<String>{
        val c=androidx.compose.ui.platform.LocalContext.current
        val id=s.id.value
        LaunchedEffect(id){ ensure(c,id) }
        val rev=revision
        val sysRev=systemRevision[id] ?: 0
        return remember(rev,sysRev,s.id,g){cached(s,g)}
    }
    private fun cached(s:GameSystem,g:Game):List<String>{
        val key=Key(s.id.value,g.fileName,g.title,g.datName,g.basedOn,g.coverOverride,g.thumbs,g.thumbName)
        val gen=generation.get()
        synchronized(cache){ cache[key]?.takeIf { it.generation==gen }?.let { return it.urls } }
        val urls=models(s.id.value,g.fileName,g.title,g,s)
        synchronized(cache){ cache[key]=Cached(gen,urls) }
        return urls
    }
    @Composable fun first(s:GameSystem,g:Game)=list(s,g).firstOrNull()
    /** Versão da tabela de capas de um console (lida na composição, como [revision]). */
    fun systemRevisionOf(id:String)=systemRevision[id] ?: 0
}

@Composable fun StorePoster(e:StoreEntry,modifier:androidx.compose.ui.Modifier) {
    val c=androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(e.system){ CoverLibrary.ensure(c,e.system.value) }
    val urls=remember(e,CoverLibrary.revision,CoverLibrary.systemRevisionOf(e.system.value)){CoverLibrary.models(e.system.value,e.fileName,e.title,store=e.storeCoverModel())}
    var pos by remember(urls,CoverLibrary.retry){mutableIntStateOf(0)}
    urls.getOrNull(pos)?.let { u -> key(u,CoverLibrary.retry) {
        coil3.compose.AsyncImage(u,null,modifier,contentScale=androidx.compose.ui.layout.ContentScale.Fit,onError={if(urls.getOrNull(pos)==u)pos++})
    } }
}
