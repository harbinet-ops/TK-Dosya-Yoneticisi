package com.tk.dosyoneticisi

import android.Manifest
import android.app.ActivityManager
import android.content.*
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.drawable.Icon as AndroidIcon
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var requestPage by mutableStateOf("")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPage = intent.getStringExtra("page") ?: ""
        setContent { TKApp(requestPage) }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestPage = intent.getStringExtra("page") ?: ""
    }
}

private val Blue = Color(0xFF1765C9)
private val light = lightColorScheme(primary=Blue, secondary=Color(0xFF426B9E), background=Color(0xFFF5F8FD), surface=Color.White)
private val dark = darkColorScheme(primary=Color(0xFF9CC7FF), secondary=Color(0xFFB6D1F7), background=Color(0xFF101824), surface=Color(0xFF172334))
private val imageExt = setOf("jpg","jpeg","png","webp","gif","bmp","heic","heif","avif","dng","tif","tiff")
private val audioExt = setOf("mp3","flac","wav","m4a","aac","ogg","opus","wma")
private val videoExt = setOf("mp4","mkv","avi","mov","webm","3gp")
private val archiveExt = setOf("zip","rar","7z","tar","gz")
private val docExt = setOf("pdf","doc","docx","txt","xlsx","xls","pptx","json","xml","csv")
private fun ext(f:File)=f.extension.lowercase(Locale.ROOT)
private fun formatSize(bytes:Long): String {
    val b=bytes.coerceAtLeast(0).toDouble()
    return when {
        b>=1_073_741_824 -> String.format(Locale("tr","TR"),"%.2f GB",b/1_073_741_824)
        b>=1_048_576 -> String.format(Locale("tr","TR"),"%.1f MB",b/1_048_576)
        b>=1024 -> String.format(Locale("tr","TR"),"%.1f KB",b/1024)
        else -> "${bytes.coerceAtLeast(0)} B"
    }
}
private data class Kind(val label:String,val icon:ImageVector,val color:Color,val extensions:Set<String>)
private val kinds = listOf(
    Kind("Resimler",Icons.Default.Image,Color(0xFF168D9C),imageExt),
    Kind("Videolar",Icons.Default.Movie,Color(0xFFCA4F72),videoExt),
    Kind("Müzikler",Icons.Default.MusicNote,Color(0xFF865BC0),audioExt),
    Kind("Belgeler",Icons.Default.Description,Blue,docExt),
    Kind("APK",Icons.Default.Android,Color(0xFF359A60),setOf("apk","xapk","apks")),
    Kind("Arşivler",Icons.Default.FolderZip,Color(0xFFB97B1B),archiveExt)
)
private fun kind(f:File):Kind=if(f.isDirectory) Kind("Klasör",Icons.Default.Folder,Color(0xFFD39A2B),emptySet())
    else kinds.firstOrNull { ext(f) in it.extensions } ?: Kind("Dosya",Icons.Default.InsertDriveFile,Color(0xFF74859B),emptySet())
private data class ActionDialog(val action:String,val files:List<File>,val suggested:String="")
private data class TrashRow(val engine:FileEngine,val item:FileEngine.TrashItem)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun TKApp(requestPage:String) {
    val context=LocalContext.current
    val prefs=remember { CleanupSettings.prefs(context) }
    var theme by remember { mutableStateOf(prefs.getString("theme","Sistem") ?: "Sistem") }
    var hidden by remember { mutableStateOf(prefs.getBoolean("hidden",false)) }
    var thumbs by remember { mutableStateOf(prefs.getBoolean("thumbs",true)) }
    var showExt by remember { mutableStateOf(prefs.getBoolean("extensions",true)) }
    var grid by remember { mutableStateOf(prefs.getBoolean("grid",false)) }
    var permission by remember { mutableStateOf(DeviceStorage.permitted(context)) }
    val permissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        permission=DeviceStorage.permitted(context)
    }
    val legacy=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permission=DeviceStorage.permitted(context)
    }
    fun requestAccess() {
        if(Build.VERSION.SDK_INT>=30) {
            try { permissionLauncher.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+context.packageName))) }
            catch(_:Exception) { permissionLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else legacy.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }
    var roots by remember { mutableStateOf(DeviceStorage.roots(context)) }
    var current by remember { mutableStateOf(roots.first()) }
    var advancedPath by remember { mutableStateOf("") }
    var galleryTab by remember { mutableStateOf("Tüm resimler") }
    var galleryAlbum by remember { mutableStateOf<String?>(null) }
    var galleryAlbumMove by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(if(requestPage=="gallery") "Galeri" else "Ana sayfa") }
    LaunchedEffect(requestPage) { if(requestPage=="gallery") page="Galeri" }
    var sort by remember { mutableStateOf(if(requestPage=="gallery")"Tarih" else "İsim") }
    var ascending by remember { mutableStateOf(requestPage!="gallery") }
    var files by remember { mutableStateOf(emptyList<File>()) }
    var selected by remember { mutableStateOf(emptySet<File>()) }
    var clip by remember { mutableStateOf(emptyList<File>()) }
    var moveClip by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<ActionDialog?>(null) }
    var text by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<Kind?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var visited by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var photo by remember { mutableStateOf<File?>(null) }
    var photoEditing by remember { mutableStateOf(false) }
    var zipRequest by remember { mutableStateOf<File?>(null) }
    var trash by remember { mutableStateOf(emptyList<TrashRow>()) }
    var stats by remember { mutableStateOf(emptyMap<String,Long>()) }
    var menu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites",emptySet())?.toSet() ?: emptySet()) }
    val registeredAlbums=remember(refresh) { prefs.getStringSet("gallery_albums",emptySet())?.toSet() ?: emptySet() }
    val albumGroups=remember(files,registeredAlbums,page) {
        if(page=="Galeri"){
            val grouped=files.groupBy { it.parent ?: "" }.toMutableMap()
            registeredAlbums.filter{File(it).isDirectory}.forEach{grouped.putIfAbsent(it,emptyList())}
            grouped.toSortedMap(compareBy<String>{File(it).name.lowercase(Locale("tr","TR"))}.thenBy{it})
        } else emptyMap()
    }
    val scope=rememberCoroutineScope()
    val snackbar=remember { SnackbarHostState() }
    fun toast(message:String) { scope.launch { snackbar.showSnackbar(message) } }
    var pendingApk by rememberSaveable { mutableStateOf<String?>(null) }
    var installPermissionPrompt by rememberSaveable { mutableStateOf(false) }
    fun launchApk(f:File) {
        if(busy)return
        busy=true
        scope.launch {
            try {
                val uri=withContext(Dispatchers.IO){ApkInstall.prepare(context,f)}
                try { context.startActivity(ApkInstall.intent(context,uri)) }
                catch(_:ActivityNotFoundException) { context.startActivity(ApkInstall.intent(context,uri,true)) }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){error="APK açılamadı: "+(e.message ?: "Android paket yükleyicisi kullanılamıyor.")}
            finally { busy=false }
        }
    }
    val apkPermissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        val f=pendingApk?.let(::File)
        pendingApk=null
        installPermissionPrompt=false
        if(f!=null){
            if(context.packageManager.canRequestPackageInstalls())launchApk(f)
            else toast("Kurulum izni verilmedi. APK kurulmadı.")
        }
    }
    fun installApk(f:File){
        if(busy)return
        if(context.packageManager.canRequestPackageInstalls())launchApk(f)
        else { pendingApk=f.absolutePath;installPermissionPrompt=true }
    }
    var downloadDates by remember { mutableStateOf<Map<String,Long>>(emptyMap()) }
    LaunchedEffect(files,page,refresh){
        downloadDates=emptyMap()
        if(page in listOf("Dosyalar","Arama","Favoriler")){
            downloadDates=withContext(Dispatchers.IO){
                try{FileDates.downloadAdded(context,files)}
                catch(e:CancellationException){throw e}
                catch(_:Exception){emptyMap()}
            }
        }
    }
    fun dateLine(f:File)=FileDates.summary(f,downloadDates[f.absolutePath])
    fun fileDetails(f:File):String {
        val added=downloadDates[f.absolutePath]
        val date=if(added!=null)"\nİndirilenlere eklenme (Android kaydı): ${FileDates.format(added)}" else ""
        return "${f.name}\n${f.path}\nTür: ${if(f.isDirectory) "Klasör" else ext(f).ifBlank { "Dosya" }.uppercase(Locale.ROOT)}\n${if(f.isFile) "Boyut: ${formatSize(f.length())}" else "Klasör"}$date\nSon değiştirilme: ${FileDates.format(f.lastModified())}"
    }
    var update by remember { mutableStateOf<TkUpdate?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var autoUpdates by remember { mutableStateOf(prefs.getBoolean("autoUpdates",true)) }
    fun checkUpdates(manual:Boolean) {
        if(checkingUpdate) return
        checkingUpdate=true
        scope.launch {
            try {
                val available=withContext(Dispatchers.IO){UpdateCheck.fetch(context)}
                if(available!=null){update=available}
                else if(manual)toast("En güncel sürümü kullanıyorsunuz.")
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(manual)toast("Güncelleme bilgisine erişilemedi. Yayın veya internet bağlantısını kontrol edin.")}
            finally{checkingUpdate=false}
        }
    }
    LaunchedEffect(autoUpdates) {
        if(autoUpdates){
            val now=System.currentTimeMillis()
            val last=prefs.getLong("lastUpdateAttempt",0L)
            if(last>now || now-last>=86_400_000L){
                prefs.edit().putLong("lastUpdateAttempt",now).apply()
                checkUpdates(false)
            }
        }
    }

    fun changePage(p:String) { if(busy) return; page=p; selected=emptySet(); category=null; query=""; photo=null;photoEditing=false
        if(p=="Galeri"){galleryTab="Tüm resimler";galleryAlbum=null;sort="Tarih";ascending=false}
    }
    fun openFolder(f:File) {
        if(busy) return
        val root=android.os.Environment.getExternalStorageDirectory().canonicalPath
        if(f.path==root+"/Android/obb"||f.path==root+"/Android/data"||f.path.startsWith(root+"/Android/obb/")||f.path.startsWith(root+"/Android/data/")) {
            advancedPath=f.path;changePage("Gelişmiş erişim")
        } else { current=f;changePage("Dosyalar") }
    }
    fun begin(action:String,items:List<File>,suggestion:String="") { text=suggestion; dialog=ActionDialog(action,items,suggestion) }
    fun runOp(success:String,onSuccess:()->Unit={},operation:()->Unit) {
        if(busy) return
        busy=true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { operation() }
                selected=emptySet()
                onSuccess()
                refresh++
                toast(success)
            } catch(e:Exception) { error=e.message ?: "İşlem tamamlanamadı"; refresh++ }
            finally { busy=false }
        }
    }
    fun pasteInto(target:File) {
        if(busy || clip.isEmpty())return
        val sources=clip.toList();val moving=moveClip
        menu=false
        runOp("İşlem tamamlandı",onSuccess={clip=emptyList()}) {
            sources.forEach { f -> val e=DeviceStorage.engine(context,f);if(moving)e.move(f,target) else e.copy(f,target) }
        }
    }
    fun shareFile(f:File,share:Boolean=false) {
        try {
            val uri=FileProvider.getUriForFile(context,context.packageName+".files",f)
            val mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(f)) ?: "application/octet-stream"
            val intent=if(share) Intent(Intent.ACTION_SEND).apply { type=mime; putExtra(Intent.EXTRA_STREAM,uri) }
                else Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(intent,if(share) "Paylaş" else "Birlikte aç"))
        } catch(e:Exception) { error="Dosya açılamadı: "+(e.message ?: "") }
    }
    fun transfer(items:List<File>) {
        try{
            if(items.any{!it.isFile}||items.isEmpty())throw IllegalArgumentException("Aktarmak için dosya seçin; klasörleri önce ZIP haline getirin.")
            val uris=ArrayList(items.map{f->DeviceStorage.engine(context,f).accessible(f);FileProvider.getUriForFile(context,context.packageName+".files",f)})
            val types=items.map{MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(it))?:"application/octet-stream"}.distinct()
            val mime=if(types.size==1)types.first() else if(types.map{it.substringBefore("/")}.distinct().size==1)types.first().substringBefore("/")+"/*" else "*/*"
            val intent=Intent(if(uris.size==1)Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply{
                type=mime
                if(uris.size==1)putExtra(Intent.EXTRA_STREAM,uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris)
                clipData=ClipData.newUri(context.contentResolver,"TK Dosyaları",uris.first()).apply{uris.drop(1).forEach{addItem(ClipData.Item(it))}}
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent,"Dosyaları aktar"))
        }catch(e:Exception){error=e.message?:"Dosyalar aktarılamadı"}
    }
    fun open(f:File) {
        when {
            f.name in listOf("obb","data") && f.parentFile?.name=="Android" -> openFolder(f)
            f.isDirectory -> openFolder(f)
            ext(f) in imageExt -> {photoEditing=false;photo=f}
            ext(f)=="zip" -> zipRequest=f
            ext(f)=="apk" -> installApk(f)
            ext(f) in setOf("xapk","apks") -> info="Bu dosya birden fazla APK içerebilir. Bu sürüm yalnız normal .apk dosyalarını Android yükleyicisiyle kurabilir."
            else -> shareFile(f)
        }
    }
    fun toggle(f:File) { selected=if(f in selected) selected-f else selected+f }
    fun showFileActions(f:File) {
        if(busy)return
        selected=selected+f
        menu=true
    }
    // Refresh the visible file view when external apps create, move, finish writing or delete files.
    // Batch related OS notifications so a download does not restart the scan for every change.
    DisposableEffect(permission,page,current,roots) {
        val changes=kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
        val visiblePage=permission && page in listOf("Dosyalar","Arama","Favoriler","Galeri")
        val watchers=mutableListOf<FileObserver>()
        var observer:android.database.ContentObserver?=null
        var refreshJob:Job?=null
        if(visiblePage) {
            val targets=if(page=="Dosyalar") listOf(current) else
                (listOf(current)+roots.flatMap{root->listOf(root,File(root,"Download"),File(root,"Downloads"))})
            val mask=FileObserver.CREATE or FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or
                FileObserver.MOVED_FROM or FileObserver.DELETE or FileObserver.DELETE_SELF or FileObserver.MOVE_SELF
            targets.distinct().filter{it.isDirectory}.forEach{folder->
                runCatching {
                    @Suppress("DEPRECATION")
                    val watcher=object:FileObserver(folder.absolutePath,mask) {
                        override fun onEvent(event:Int,path:String?) {
                            changes.trySend(Unit)
                        }
                    }
                    watcher.startWatching()
                    watchers.add(watcher)
                }
            }
            if(page!="Dosyalar") {
                // Indexed changes also cover downloads and media outside the standard download folder.
                val mediaObserver=object:android.database.ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange:Boolean) {
                        changes.trySend(Unit)
                    }
                }
                observer=mediaObserver
                runCatching {
                    context.contentResolver.registerContentObserver(android.provider.MediaStore.Files.getContentUri("external"),true,mediaObserver)
                }
                if(Build.VERSION.SDK_INT>=29)runCatching {
                    context.contentResolver.registerContentObserver(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,true,mediaObserver)
                }
            }
            refreshJob=scope.launch {
                while(isActive) {
                    changes.receive()
                    delay(750)
                    while(changes.tryReceive().isSuccess) { /* coalesce notifications */ }
                    if(!busy)refresh++
                }
            }
        }
        onDispose {
            refreshJob?.cancel()
            changes.close()
            watchers.forEach{it.stopWatching()}
            observer?.let{runCatching{context.contentResolver.unregisterContentObserver(it)}}
        }
    }
    LaunchedEffect(permission,page,current,hidden,query,category,refresh) {
        roots=DeviceStorage.roots(context)
        scanError=null; visited=0
        if(!permission) { files=emptyList(); trash=emptyList(); return@LaunchedEffect }
        if(page=="Ana sayfa" || page=="Ayarlar" || page=="Cihaz bilgileri" || page=="Gelişmiş erişim" || page=="FTP") return@LaunchedEffect
        scanning=true; files=emptyList()
        try {
            val job=coroutineContext.job
            val count=java.util.concurrent.atomic.AtomicInteger(0)
            val progress=launch { while(isActive) { visited=count.get(); delay(200) } }
            try {
                when(page) {
                    "Dosyalar" -> files=withContext(Dispatchers.IO) { DeviceStorage.engine(context,current).list(current,hidden) }
                    "Arama" -> {
                        if(query.isNotBlank() || category!=null) {
                            delay(250)
                            files=withContext(Dispatchers.IO) {
                                val result=mutableListOf<File>()
                                for(root in roots) {
                                    if(result.size>=5000) break
                                    val e=FileEngine(root)
                                    if(category==null) result.addAll(e.search(query,hidden,5000-result.size) { job.ensureActive(); count.incrementAndGet() })
                                    else e.walk(root,hidden) { f -> job.ensureActive(); count.incrementAndGet()
                                        if(f.isFile && ext(f) in category!!.extensions) result.add(f)
                                        result.size<5000
                                    }
                                }
                                result.distinct()
                            }
                        }
                    }
                    "Galeri" -> files=withContext(Dispatchers.IO) {
                        val result=mutableListOf<File>()
                        for(root in roots) {
                            FileEngine(root).walk(root,hidden) { f -> job.ensureActive(); count.incrementAndGet()
                                if(f.isFile && ext(f) in imageExt) result.add(f)
                                true
                            }
                        }
                        result.distinct().sortedByDescending { it.lastModified() }
                    }
                    "Favoriler" -> files=withContext(Dispatchers.IO) { favorites.map(::File).filter { f -> f.exists() && runCatching { DeviceStorage.engine(context,f).safe(f) }.isSuccess } }
                    "Geri dönüşüm" -> trash=withContext(Dispatchers.IO) { roots.flatMap { r -> val e=FileEngine(r); e.trashItems().map { TrashRow(e,it) } } }
                    "Analiz" -> stats=withContext(Dispatchers.IO) {
                        val sums=mutableMapOf<String,Long>()
                        roots.forEach { r -> FileEngine(r).walk(r,true) { f ->
                            job.ensureActive(); count.incrementAndGet()
                            if(f.isFile) { val k=kind(f).label; sums[k]=(sums[k] ?: 0)+f.length() }; true
                        } }
                        sums.toSortedMap()
                    }
                }
            } finally { progress.cancel(); visited=count.get() }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { scanError=e.message ?: "Erişim hatası" }
        finally { scanning=false }
    }
    val sorted=remember(files,sort,ascending,page,galleryTab,galleryAlbum,favorites,downloadDates) {
        val cmp=when(sort) { "Boyut" -> compareBy<File>{it.length()}; "Tarih" -> compareBy<File>{downloadDates[it.absolutePath] ?: it.lastModified()}; "Uzantı" -> compareBy<File>{ext(it)}; else -> compareBy<File>{it.name.lowercase(Locale("tr","TR"))} }
        if(page=="Galeri") {
            val visible=when(galleryTab){
                "Albümler" -> if(galleryAlbum==null)emptyList() else files.filter{it.parent==galleryAlbum}
                "Favoriler" -> files.filter{it.path in favorites}
                else -> files
            }
            visible.sortedWith(if(ascending)cmp else cmp.reversed())
        } else files.sortedWith(compareBy<File>{!it.isDirectory}.then(if(ascending)cmp else cmp.reversed()))
    }
    BackHandler(enabled=photo!=null || selected.isNotEmpty() || page!="Ana sayfa") {
        if(busy) return@BackHandler
        when {
            photo!=null -> if(photoEditing)photoEditing=false else photo=null
            selected.isNotEmpty() -> selected=emptySet()
            page=="Galeri" && galleryAlbum!=null -> galleryAlbum=null
            page=="Dosyalar" && current !in roots -> current=current.parentFile ?: roots.first()
            else -> changePage("Ana sayfa")
        }
    }
    MaterialTheme(colorScheme=if(theme=="Koyu" || (theme=="Sistem" && isSystemInDarkTheme())) dark else light) {
        Scaffold(
            containerColor=MaterialTheme.colorScheme.background,
            snackbarHost={ SnackbarHost(snackbar) },
            topBar={
                TopAppBar(
                    title={ Column { Text(if(selected.isNotEmpty()) "${selected.size} seçildi" else if(page=="Ana sayfa") "TK Dosya Yöneticisi" else page, maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(page=="Ana sayfa") Text("Dosyalarınız, kontrolünüzde",style=MaterialTheme.typography.labelSmall) } },
                    navigationIcon={ if(page!="Ana sayfa" || selected.isNotEmpty()) IconButton(onClick={ if(selected.isNotEmpty())selected=emptySet() else if(page=="Galeri" && galleryAlbum!=null)galleryAlbum=null else changePage("Ana sayfa") }) { Icon(Icons.Default.ArrowBack,"Geri") } },
                    actions={
                        if(selected.isNotEmpty()) {
                            IconButton(onClick={selected=sorted.toSet()},enabled=!busy){Icon(Icons.Default.SelectAll,"Tümünü seç")}
                            IconButton(onClick={menu=true},enabled=!busy){Icon(Icons.Default.MoreVert,"Dosya işlemleri")}
                        } else {
                            IconButton(onClick={changePage("Arama")},enabled=!busy){Icon(Icons.Default.Search,"Ara")}
                            IconButton(onClick={menu=true},enabled=!busy){Icon(Icons.Default.Menu,"Menü")}
                        }
                        DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                            if(selected.isNotEmpty()) {
                                val chosen=selected.toList()
                                if(page=="Galeri"){
                                    DropdownMenuItem(text={Text("Favorilere ekle / kaldır")},onClick={
                                        val paths=chosen.map{it.path}.toSet()
                                        favorites=if(paths.all{it in favorites})favorites-paths else favorites+paths
                                        prefs.edit().putStringSet("favorites",favorites).apply();menu=false;selected=emptySet()
                                    })
                                    DropdownMenuItem(text={Text("Albüme taşı")},onClick={menu=false;galleryAlbumMove=true})
                                }
                                DropdownMenuItem(text={Text("Kopyala")},onClick={clip=chosen;moveClip=false;selected=emptySet();menu=false;toast("Hedef klasöre gidip Yapıştır'a basın")})
                                DropdownMenuItem(text={Text("Kes (taşı)")},onClick={clip=chosen;moveClip=true;selected=emptySet();menu=false;toast("Hedef klasöre gidip Yapıştır'a basın")})
                                 val pasteTarget=chosen.singleOrNull()?.let { if(it.isDirectory)it else it.parentFile }
                                     ?: if(page=="Dosyalar")current else null
                                 if(clip.isNotEmpty() && pasteTarget!=null) {
                                     DropdownMenuItem(text={Text(if(chosen.singleOrNull()?.isDirectory==true)"Klasöre yapıştır" else "Yapıştır")},onClick={pasteInto(pasteTarget)})
                                 }
                                if(chosen.size==1) {
                                    val f=chosen.first()
                                    DropdownMenuItem(text={Text("Yeniden adlandır")},onClick={menu=false;begin("Yeniden adlandır",chosen,f.name)})
                                    if(page!="Galeri") DropdownMenuItem(text={Text("Favorilere ekle / kaldır")},onClick={favorites=if(f.path in favorites)favorites-f.path else favorites+f.path;prefs.edit().putStringSet("favorites",favorites).apply();menu=false;selected=emptySet();refresh++})
                                    if(f.isFile) DropdownMenuItem(text={Text("Paylaş")},onClick={menu=false;shareFile(f,true)})
                                    if(f.isFile&&ext(f)=="zip") DropdownMenuItem(text={Text("ZIP çıkart")},onClick={menu=false;zipRequest=f})
                                    if(f.isFile&&ext(f)=="apk") DropdownMenuItem(text={Text("APK yükle")},leadingIcon={Icon(Icons.Default.Android,null)},onClick={menu=false;selected=emptySet();installApk(f)})
                                    DropdownMenuItem(text={Text("Ayrıntılar")},onClick={menu=false;info=fileDetails(f)})
                                }
                                DropdownMenuItem(text={Text("Dosyaları aktar")},leadingIcon={Icon(Icons.Default.Share,null)},onClick={menu=false;transfer(chosen)})
                                DropdownMenuItem(text={Text("Sıkıştır (ZIP)")},onClick={menu=false;begin("ZIP oluştur",chosen,if(chosen.size==1) chosen.first().nameWithoutExtension else "Dosyalarım")})
                                DropdownMenuItem(text={Text("Geri dönüşüm kutusuna taşı",color=MaterialTheme.colorScheme.error)},onClick={menu=false;begin("Sil",chosen)})
                            } else {
                                DropdownMenuItem(text={Text(if(hidden)"Gizli dosyaları gizle" else "Gizli dosyaları göster")},onClick={hidden=!hidden;prefs.edit().putBoolean("hidden",hidden).apply();menu=false})
                                DropdownMenuItem(text={Text("Yenile")},onClick={refresh++;menu=false})
                                DropdownMenuItem(text={Text("Cihaz bilgileri")},onClick={menu=false;changePage("Cihaz bilgileri")})
                                DropdownMenuItem(text={Text("Depolama analizi")},onClick={menu=false;changePage("Analiz")})
                                DropdownMenuItem(text={Text("Dosyaları aktar")},leadingIcon={Icon(Icons.Default.Share,null)},onClick={menu=false;changePage("Dosyalar");toast("Aktarmak istediğin dosyaya basılı tut; seçtikten sonra menüden Dosyaları aktar'a bas.")})
                                DropdownMenuItem(text={Text("Ayarlar")},leadingIcon={Icon(Icons.Default.Settings,null)},onClick={menu=false;changePage("Ayarlar")})
                                DropdownMenuItem(text={Text("Güncellemeleri kontrol et")},onClick={menu=false;checkUpdates(true)},enabled=!checkingUpdate)
                                DropdownMenuItem(text={Text("FTP")},leadingIcon={Icon(Icons.Default.Wifi,null)},onClick={menu=false;changePage("FTP")})
                                DropdownMenuItem(text={Text("Gelişmiş erişim")},onClick={menu=false;advancedPath="";changePage("Gelişmiş erişim")})
                            }
                        }
                    })
            },
            bottomBar={ if(photo==null) NavigationBar {
                listOf("Ana sayfa" to Icons.Default.Home,"Dosyalar" to Icons.Default.Folder).forEach { (label,icon) ->
                    NavigationBarItem(selected=page==label,onClick={changePage(label)},icon={Icon(icon,null)},label={Text(label,maxLines=1)},enabled=!busy)
                }
            } }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(!permission && page !in listOf("Ayarlar","Cihaz bilgileri","Gelişmiş erişim")) {
                    Card(Modifier.fillMaxWidth().padding(16.dp)) { Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text("Dosya erişimi",style=MaterialTheme.typography.titleLarge)
                        Text("Dosyaları taramak ve yönetmek için depolama izni gerekir. İzin yalnızca bu cihazda dosya işlemleri için kullanılır. Root ve Shizuku zorunlu değildir.")
                        Button(onClick={requestAccess()}) { Text("Depolama izni ver") }
                    } }
                } else when(page) {
                    "Ana sayfa" -> LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        item {
                            Text("Depolama",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                        }
                        items(roots) { r ->
                            val total=r.totalSpace; val free=r.usableSpace; val used=(total-free).coerceAtLeast(0)
                            Card(onClick={openFolder(r)},colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)) {
                                Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Icon(Icons.Default.Storage,null,Modifier.size(32.dp)); Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) { Text(if(r==roots.first())"Dahili depolama" else "Harici depolama",fontWeight=FontWeight.Bold);Text("${formatSize(free)} boş • ${formatSize(total)} toplam") }
                                        Icon(Icons.Default.ChevronRight,null)
                                    }
                                    LinearProgressIndicator(progress={if(total>0)(used.toDouble()/total).toFloat().coerceIn(0f,1f) else 0f},modifier=Modifier.fillMaxWidth())
                                }
                            }
                        }
                        item { Text("Dosya türleri",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold) }
                        items(kinds.chunked(3)) { group ->
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                group.forEach { k ->
                                    Card(onClick={changePage("Arama");category=k},modifier=Modifier.weight(1f)) {
                                        Column(Modifier.fillMaxWidth().padding(vertical=18.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                            Icon(k.icon,k.label,tint=k.color,modifier=Modifier.size(32.dp)); Text(k.label,style=MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }
                        item { Text("Araçlar",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold) }
                        items(listOf("Galeri" to Icons.Default.PhotoLibrary,"Favoriler" to Icons.Default.Star,"Geri dönüşüm" to Icons.Default.DeleteOutline,"Gelişmiş erişim" to Icons.Default.Security)) { (name,icon) ->
                            Card(onClick={if(name=="Gelişmiş erişim")advancedPath="";changePage(name)}) { ListItem(headlineContent={Text(if(name=="Galeri")"TK Galeri" else name)},leadingContent={Icon(icon,null,tint=MaterialTheme.colorScheme.primary)},trailingContent={Icon(Icons.Default.ChevronRight,null)}) }
                        }
                    }
                    "Dosyalar","Arama","Favoriler","Galeri" -> {
                        if(page=="Arama") OutlinedTextField(value=query,onValueChange={query=it;category=null;selected=emptySet()},singleLine=true,modifier=Modifier.fillMaxWidth().padding(12.dp),placeholder={Text("Tüm erişilebilir depolamada ara: .apk, .zip…")},leadingIcon={Icon(Icons.Default.Search,null)},trailingIcon={IconButton(onClick={query="";category=null}){Icon(Icons.Default.Close,"Temizle")}})
                        if(page=="Dosyalar") {
                            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                                IconButton(onClick={if(current !in roots) current=current.parentFile ?: roots.first() else changePage("Ana sayfa")}){Icon(Icons.Default.ArrowUpward,"Üst klasör")}
                                Text(current.path,Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                                IconButton(onClick={begin("Klasör oluştur",emptyList(),"Yeni klasör")},enabled=!busy){Icon(Icons.Default.CreateNewFolder,"Yeni klasör")}
                            }
                            if(clip.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text("${clip.size} öğe • ${if(moveClip)"Taşı" else "Kopyala"}",Modifier.weight(1f))
                                TextButton(enabled=!busy,onClick={pasteInto(current)}){Text("Yapıştır")}
                                IconButton(onClick={clip=emptyList()}){Icon(Icons.Default.Close,"İptal")}
                            }
                        }
                        if(page=="Galeri") Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text("TK Galeri",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                            TextButton(onClick={
                                val mgr=context.getSystemService(ShortcutManager::class.java)
                                if(mgr.isRequestPinShortcutSupported) {
                                    val shortcut=ShortcutInfo.Builder(context,"tk-gallery").setShortLabel("TK Galeri")
                                        .setIcon(AndroidIcon.createWithResource(context,R.drawable.ic_tk_gallery))
                                        .setIntent(Intent(context,MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("page","gallery")).build()
                                    mgr.requestPinShortcut(shortcut,null)
                                } else toast("Ana ekran kısayolu desteklenmiyor")
                            }) { Text("Ana ekrana ekle") }
                        }
                        if(page=="Galeri"){
                            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                listOf("Tüm resimler","Albümler","Favoriler").forEach{g->FilterChip(selected=galleryTab==g,enabled=!busy,onClick={galleryTab=g;galleryAlbum=null;selected=emptySet()},label={Text(g)})}
                            }
                            if(galleryTab=="Albümler"){
                                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                                    if(galleryAlbum!=null)IconButton(onClick={galleryAlbum=null;selected=emptySet()}){Icon(Icons.Default.ArrowBack,"Albüm listesi")}
                                    Text(galleryAlbum?.let{File(it).name}?:"Albümler",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                                    TextButton(enabled=!busy,onClick={begin("Albüm oluştur",emptyList(),"Yeni albüm")}){Icon(Icons.Default.CreateNewFolder,null);Text("Albüm oluştur")}
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(if(scanning)"Taranıyor • $visited" else if(page=="Galeri" && galleryTab=="Albümler" && galleryAlbum==null)"${albumGroups.size} albüm" else "${sorted.size} öğe${if(sorted.size>=5000 && page=="Arama")" (sonuç sınırı)" else ""}",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                            Box {
                                TextButton(onClick={sortMenu=true}){Icon(Icons.Default.Sort,null); Text(sort)}
                                DropdownMenu(expanded=sortMenu,onDismissRequest={sortMenu=false}) {
                                    listOf("İsim","Tarih","Boyut","Uzantı").forEach { s -> DropdownMenuItem(text={Text(s)},onClick={sort=s;sortMenu=false}) }
                                    DropdownMenuItem(text={Text(if(ascending)"Azalan" else "Artan")},onClick={ascending=!ascending;sortMenu=false})
                                }
                            }
                            IconButton(onClick={grid=!grid;prefs.edit().putBoolean("grid",grid).apply()}){Icon(if(grid)Icons.Default.ViewList else Icons.Default.GridView,"Görünümü değiştir")}
                        }
                        if(scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if(scanError!=null) Text(scanError!!,Modifier.padding(16.dp),color=MaterialTheme.colorScheme.error)
                        if(page=="Galeri" && galleryTab=="Albümler" && galleryAlbum==null) {
                            if(albumGroups.isEmpty()&&!scanning)Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("Henüz albüm yok")}
                            else LazyVerticalGrid(columns=GridCells.Adaptive(142.dp),contentPadding=PaddingValues(12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                                items(albumGroups.entries.toList(),key={it.key}){album->
                                    Card(onClick={galleryAlbum=album.key;selected=emptySet()}){
                                        Column(Modifier.fillMaxWidth().padding(8.dp)){
                                            val cover=album.value.firstOrNull()
                                            if(cover!=null)FileThumb(cover,true,Modifier.fillMaxWidth().aspectRatio(1.35f))else Box(Modifier.fillMaxWidth().aspectRatio(1.35f),contentAlignment=Alignment.Center){Icon(Icons.Default.Folder,null,Modifier.size(52.dp))}
                                            Text(File(album.key).name,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                                            Text("${album.value.size} resim",style=MaterialTheme.typography.labelSmall)
                                            Text(File(album.key).parent?:album.key,style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                        else if(!scanning && scanError==null && sorted.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text(if(page=="Arama" && query.isBlank() && category==null)"Dosya adı veya uzantısı yazın" else "Öğe bulunamadı")}
                        else if(page=="Galeri" || grid) LazyVerticalGrid(columns=GridCells.Adaptive(110.dp),contentPadding=PaddingValues(12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            items(sorted,key={it.path}) { f ->
                                Card(Modifier.combinedClickable(onClick={if(!busy){if(selected.isNotEmpty())toggle(f)else open(f)}},onLongClick={showFileActions(f)}),colors=CardDefaults.cardColors(containerColor=if(f in selected)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                        FileThumb(f,thumbs,Modifier.fillMaxWidth().aspectRatio(1f)); Text(if(showExt||f.isDirectory)f.name else f.nameWithoutExtension,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium)
                                        if(page!="Galeri"){
                                            Text(dateLine(f),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                            if(f.isFile)Text(formatSize(f.length()),style=MaterialTheme.typography.labelSmall)
                                        }
                                        if(f in selected) Icon(Icons.Default.CheckCircle,"Seçili",tint=MaterialTheme.colorScheme.primary)
                                        else if(page=="Galeri"&&f.path in favorites)Icon(Icons.Default.Star,"Favori",tint=Color(0xFFE1A72F))
                                    }
                                }
                            }
                        } else LazyColumn(contentPadding=PaddingValues(horizontal=12.dp,vertical=4.dp)) {
                            items(sorted,key={it.path}) { f ->
                                val name=if(showExt||f.isDirectory) f.name else f.nameWithoutExtension
                                ListItem(headlineContent={Text(name,maxLines=1,overflow=TextOverflow.Ellipsis)},supportingContent={
                                    Column {
                                        Text(if(f.isDirectory)"Klasör" else formatSize(f.length()),style=MaterialTheme.typography.bodySmall)
                                        Text(dateLine(f),style=MaterialTheme.typography.bodySmall)
                                        if(page=="Arama"||page=="Favoriler")Text(f.parent.orEmpty(),style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                                    }
                                },leadingContent={FileThumb(f,thumbs,Modifier.size(44.dp))},trailingContent={if(f in selected)Icon(Icons.Default.CheckCircle,"Seçili",tint=MaterialTheme.colorScheme.primary)else IconButton(onClick={showFileActions(f)},enabled=!busy){Icon(Icons.Default.MoreVert,"İşlemler")}},
                                    colors=ListItemDefaults.colors(containerColor=if(f in selected)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background),
                                    modifier=Modifier.combinedClickable(onClick={if(!busy){if(selected.isNotEmpty()) toggle(f) else open(f)}},onLongClick={showFileActions(f)}))
                                HorizontalDivider()
                            }
                        }
                    }
                    "Geri dönüşüm" -> LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        item {
                            Text("${trash.size} öğe",style=MaterialTheme.typography.titleLarge)
                            Text("Buradaki dosyalar depolama alanı kullanmaya devam eder.")
                            Row {
                                TextButton(enabled=!busy&&trash.isNotEmpty(),onClick={begin("Süresi dolanları temizle",emptyList())}){Text("Süresi dolanları temizle")}
                                TextButton(enabled=!busy&&trash.isNotEmpty(),onClick={begin("Kutuyu boşalt",emptyList())}){Text("Kutuyu boşalt",color=MaterialTheme.colorScheme.error)}
                            }
                        }
                        items(trash,key={it.item.container.path}) { row ->
                            Card { Column(Modifier.padding(12.dp)) {
                                Text(row.item.original.name,fontWeight=FontWeight.Bold)
                                Text(row.item.original.parent ?: "",style=MaterialTheme.typography.bodySmall)
                                Row {
                                    TextButton(enabled=!busy,onClick={runOp("Geri yüklendi"){row.engine.restore(row.item)}}){Text("Geri yükle")}
                                    TextButton(enabled=!busy,onClick={begin("Kalıcı sil",listOf(row.item.container))}){Text("Kalıcı sil",color=MaterialTheme.colorScheme.error)}
                                }
                            } }
                        }
                        if(scanning) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        if(scanError!=null) item {Text(scanError!!,color=MaterialTheme.colorScheme.error)}
                    }
                    "Analiz" -> LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        item { Text("Depolama analizi",style=MaterialTheme.typography.titleLarge);Text("Erişilebilir dosyaların boyutları. Korumalı alanlar dahil değildir.") }
                        if(scanning) item {LinearProgressIndicator(Modifier.fillMaxWidth());Text("$visited öğe taranıyor")}
                        val total=stats.values.sum().coerceAtLeast(1)
                        items(stats.entries.toList().sortedByDescending{it.value}) { (label,value) ->
                            Card { Column(Modifier.fillMaxWidth().padding(14.dp)) { Row {Text(label,Modifier.weight(1f));Text(formatSize(value))};Spacer(Modifier.height(8.dp));LinearProgressIndicator(progress={(value.toDouble()/total).toFloat()},modifier=Modifier.fillMaxWidth()) } }
                        }
                        if(scanError!=null)item{Text(scanError!!)}
                    }
                    "FTP" -> FtpScreen(roots)
                    "Gelişmiş erişim" -> AdvancedAccessScreen(advancedPath){changePage("Ana sayfa")}
                    "Cihaz bilgileri" -> DeviceInfo(permission,roots)
                    "Ayarlar" -> SettingsPage(theme, {theme=it;prefs.edit().putString("theme",it).apply()},hidden,{hidden=it;prefs.edit().putBoolean("hidden",it).apply()},thumbs,{thumbs=it;prefs.edit().putBoolean("thumbs",it).apply()},showExt,{showExt=it;prefs.edit().putBoolean("extensions",it).apply()},permission,{requestAccess()},autoUpdates,{autoUpdates=it;prefs.edit().putBoolean("autoUpdates",it).apply()},checkingUpdate,{checkUpdates(true)})
                }
            }
        }
        dialog?.let { d ->
            val requiresName=d.action in listOf("ZIP oluştur","Yeniden adlandır","Klasör oluştur","Albüm oluştur")
            AlertDialog(onDismissRequest={dialog=null},title={Text(d.action)},text={
                if(requiresName) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(if(d.action=="ZIP oluştur")"Orijinal dosyalar korunur, arşiv kaynakların bulunduğu klasöre kaydedilir." else "Hedef ad aynı isimde başka bir öğeyle çakışmamalı.")
                    OutlinedTextField(value=text,onValueChange={text=it},label={Text("Ad")},singleLine=true)
                } else Text(when(d.action){"Sil"->"${d.files.size} öğe geri dönüşüm kutusuna taşınacak.";"Kalıcı sil","Kutuyu boşalt"->"Bu işlem geri alınamaz. Kalıcı olarak silinsin mi?";else->"Saklama süresi dolan öğeler kalıcı olarak silinecek."})
            },confirmButton={Button(enabled=!requiresName||text.isNotBlank(),onClick={
                val n=text.trim();dialog=null
                val chosen=d.files
                val snapshotTrash=trash.toList()
                runOp("İşlem tamamlandı") {
                    when(d.action) {
                        "Klasör oluştur" -> DeviceStorage.engine(context,current).mkdir(current,n)
                        "Albüm oluştur" -> {
                            val primary=roots.first();val engine=FileEngine(primary)
                            val pictures=File(primary,"Pictures").let{if(it.exists())it else engine.mkdir(primary,"Pictures")}
                            val album=engine.mkdir(pictures,n)
                            val stored=prefs.getStringSet("gallery_albums",emptySet())?.toSet()?:emptySet()
                            prefs.edit().putStringSet("gallery_albums",stored+album.path).apply()
                        }
                        "Yeniden adlandır" -> DeviceStorage.engine(context,chosen.first()).rename(chosen.first(),n)
                        "ZIP oluştur" -> {
                            val first=chosen.first(); val dest=first.parentFile ?: error("Hedef yok")
                            DeviceStorage.engine(context,first).zip(chosen,dest,if(n.endsWith(".zip",true))n else "$n.zip")
                        }
                        "Sil" -> chosen.forEach{DeviceStorage.engine(context,it).trash(it)}
                        "Kalıcı sil" -> snapshotTrash.filter{it.item.container in chosen}.forEach{it.engine.purge(it.item)}
                        "Kutuyu boşalt" -> snapshotTrash.forEach{it.engine.purge(it.item)}
                        "Süresi dolanları temizle" -> roots.forEach{FileEngine(it).purgeExpired(System.currentTimeMillis(),prefs.getInt("retention",30))}
                    }
                }
            }){Text("Onayla")}},dismissButton={TextButton(onClick={dialog=null}){Text("Vazgeç")}})
        }
        if(galleryAlbumMove)AlertDialog(onDismissRequest={galleryAlbumMove=false},title={Text("Resimleri albüme taşı")},text={
            if(albumGroups.isEmpty())Text("Önce Albümler sekmesinden yeni albüm oluşturun.")
            else LazyColumn(Modifier.heightIn(max=320.dp)){items(albumGroups.keys.toList()){target->
                TextButton(onClick={
                    val chosen=selected.toList();galleryAlbumMove=false
                    runOp("Resimler albüme taşındı"){
                        chosen.forEach{f->DeviceStorage.engine(context,f).move(f,File(target))}
                    }
                }){Column{Text(File(target).name);Text(target,style=MaterialTheme.typography.labelSmall)}}
            }}
        },confirmButton={},dismissButton={TextButton(onClick={galleryAlbumMove=false}){Text("Vazgeç")}})
        zipRequest?.let { archive ->
            ZipExtractDialog(archive,roots,hidden,onDismiss={zipRequest=null}){dir,folder,conflict->
                zipRequest=null
                if(!busy){
                    busy=true
                    scope.launch{
                        try{
                            val result=withContext(Dispatchers.IO){
                                DeviceStorage.engine(context,archive).unzipTo(archive,DeviceStorage.engine(context,dir),dir,folder,conflict)
                            }
                            selected=emptySet();refresh++
                            info="Hedef: "+result.location.path+"\nÇıkartılan öğe grubu: "+result.extracted+"\nAtlanan: "+result.skipped+"\nYeni ad verilen: "+result.renamed+"\nDeğiştirilen: "+result.replaced
                        }catch(e:CancellationException){throw e}
                        catch(e:Exception){error=e.message?:"Arşiv çıkartılamadı";refresh++}
                        finally{busy=false}
                    }
                }
            }
        }
        photo?.let { f -> key(f.path) {
            if(photoEditing)GalleryEditor(f,onClose={photoEditing=false},onSaved={refresh++;android.widget.Toast.makeText(context,"Kopya kaydedildi",android.widget.Toast.LENGTH_SHORT).show()})
            else{
                val sequence=sorted.filter{it.isFile&&ext(it) in imageExt}
                val position=sequence.indexOf(f)
                GalleryViewer(f,f.path in favorites,onClose={photo=null},onEdit={photoEditing=true},onShare={shareFile(f,true)},
                    onFavorite={favorites=if(f.path in favorites)favorites-f.path else favorites+f.path;prefs.edit().putStringSet("favorites",favorites).apply()},
                    onDelete={photo=null;runOp("Fotoğraf geri dönüşüm kutusuna taşındı"){DeviceStorage.engine(context,f).trash(f)}},
                    onExternal={shareFile(f)},
                    onPrevious=if(position>0){{photo=sequence[position-1]}}else null,
                    onNext=if(position>=0&&position<sequence.lastIndex){{photo=sequence[position+1]}}else null)
            }
        } }
        if(installPermissionPrompt)AlertDialog(
            onDismissRequest={installPermissionPrompt=false;pendingApk=null},
            title={Text("APK kurulum izni")},
            text={Text("Android, TK Dosya Yöneticisi üzerinden uygulama kurmak için ayrı izin ister. Yalnızca güvendiğiniz APK dosyalarını kurun. Ayarlarda bu kaynağa izin verdikten sonra Android kurulum ekranı açılacak; son onay yine sizde.")},
            confirmButton={Button(onClick={
                installPermissionPrompt=false
                try{apkPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+context.packageName)))}
                catch(_:Exception){pendingApk=null;error="Kurulum izni ekranı açılamadı. Android Ayarlar > Bilinmeyen uygulamaları yükle bölümünden TK Dosya Yöneticisi'ne izin verin."}
            }){Text("İzin ayarını aç")}},
            dismissButton={TextButton(onClick={installPermissionPrompt=false;pendingApk=null}){Text("Vazgeç")}}
        )
        update?.let { available ->
            AlertDialog(onDismissRequest={update=null},title={Text("Yeni sürüm hazır")},
                text={Text("Sürüm: ${available.version} (Build ${available.build})\nCihazınıza uygun: ${available.variant}\nBoyut: ${formatSize(available.size)}\n\nAPK'nızı GitHub'dan indirip Android yükleyicisiyle güncelleyebilirsiniz. Cihazın onayı gerekir.")},
                confirmButton={Button(onClick={
                    try{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(available.downloadUrl)))}
                    catch(_:Exception){toast("İndirme bağlantısı açılamadı.")}
                    update=null
                }){Text("Uygun APK'yı indir")}},
                dismissButton={TextButton(onClick={update=null}){Text("Daha sonra")}})
        }
        error?.let { message -> AlertDialog(onDismissRequest={error=null},title={Text("İşlem tamamlanamadı")},text={Text(message)},confirmButton={TextButton(onClick={error=null}){Text("Tamam")}}) }
        info?.let { message -> AlertDialog(onDismissRequest={info=null},title={Text("İşlem bilgileri")},text={Text(message)},confirmButton={TextButton(onClick={info=null}){Text("Kapat")}}) }
    }
}

@Composable
private fun FileThumb(file:File,enabled:Boolean,modifier:Modifier=Modifier) {
    val k=kind(file)
    var bitmap by remember(file.path,file.lastModified(),enabled) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file.path,file.lastModified(),enabled) {
        bitmap=if(enabled && file.isFile && ext(file) in imageExt) withContext(Dispatchers.IO) { decodeSample(file,256) } else null
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(k.color.copy(alpha=.10f)),contentAlignment=Alignment.Center) {
        if(bitmap!=null) Image(bitmap!!.asImageBitmap(),file.name,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Icon(k.icon,null,tint=k.color,modifier=Modifier.size(26.dp))
            if(!file.isDirectory&&ext(file).isNotBlank()) Text(ext(file).uppercase().take(5),color=k.color,style=MaterialTheme.typography.labelSmall)
        }
    }
}
private fun decodeSample(file:File,max:Int):Bitmap? = runCatching {
    val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    BitmapFactory.decodeFile(file.path,options)
    var sample=1
    while(maxOf(options.outWidth,options.outHeight)/sample>max*2)sample*=2
    BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=sample})
}.getOrNull()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoViewer(file:File,onClose:()->Unit,onSaved:()->Unit,onShare:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var original by remember(file.path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file.path) { original=withContext(Dispatchers.IO){decodeSample(file,2048)} }
    var rotation by remember(file){mutableFloatStateOf(0f)}
    var flip by remember(file){mutableStateOf(false)}
    var zoom by remember(file){mutableFloatStateOf(1f)}
    var saving by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    androidx.compose.ui.window.Dialog(onDismissRequest={if(!saving)onClose()},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                TopAppBar(title={Text(file.name,maxLines=1,overflow=TextOverflow.Ellipsis)},navigationIcon={IconButton(onClick=onClose,enabled=!saving){Icon(Icons.Default.Close,"Kapat")}},actions={IconButton(onClick=onShare){Icon(Icons.Default.Share,"Paylaş")}})
                Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black),contentAlignment=Alignment.Center) {
                    if(original==null) Text("Görüntü yükleniyor veya desteklenmiyor",color=Color.White)
                    else Image(original!!.asImageBitmap(),file.name,Modifier.fillMaxSize().pointerInput(file){detectTransformGestures{_,_,z,_->zoom=(zoom*z).coerceIn(1f,5f)}}.graphicsLayer{scaleX=zoom*(if(flip)-1f else 1f);scaleY=zoom;rotationZ=rotation},contentScale=ContentScale.Fit)
                }
                Row(Modifier.fillMaxWidth().padding(10.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
                    TextButton(onClick={rotation=(rotation+90)%360},enabled=!saving){Icon(Icons.Default.RotateRight,null);Text("Döndür")}
                    TextButton(onClick={flip=!flip},enabled=!saving){Icon(Icons.Default.Flip,null);Text("Aynala")}
                    TextButton(onClick={rotation=0f;flip=false;zoom=1f},enabled=!saving){Text("Sıfırla")}
                }
                Text("Önizleme boyutunda JPEG kopya kaydedilir. Orijinal değiştirilmez.",Modifier.padding(horizontal=16.dp),style=MaterialTheme.typography.bodySmall)
                Button(onClick={
                    val src=original ?: return@Button; val angle=rotation;val mirrored=flip;saving=true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                val engine=DeviceStorage.engine(context,file)
                                val dir=file.parentFile ?: error("Klasör yok")
                                val dest=engine.safe(File(dir,file.nameWithoutExtension+"_TK_"+System.currentTimeMillis()+".jpg"))
                                val matrix=Matrix().apply{postScale(if(mirrored)-1f else 1f,1f);postRotate(angle)}
                                val edited=Bitmap.createBitmap(src,0,0,src.width,src.height,matrix,true)
                                val temp=File(dir,".tk-photo-"+java.util.UUID.randomUUID())
                                try { FileOutputStream(temp).use{check(edited.compress(Bitmap.CompressFormat.JPEG,95,it))};java.nio.file.Files.move(temp.toPath(),dest.toPath()) }
                                finally { if(temp.exists())temp.delete();if(edited!==src)edited.recycle() }
                            }
                            onSaved();onClose()
                        } catch(e:Exception){error=e.message ?: "Kaydedilemedi"}finally{saving=false}
                    }
                },enabled=original!=null&&!saving,modifier=Modifier.fillMaxWidth().padding(16.dp)){Text(if(saving)"Kaydediliyor…" else "Kopya olarak kaydet")}
                error?.let{Text(it,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(12.dp))}
            }
        }
    }
}

@Composable
private fun DeviceInfo(permission:Boolean,roots:List<File>) {
    val context=LocalContext.current
    val mem=remember { ActivityManager.MemoryInfo().also{context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)} }
    val shizuku=remember { runCatching{context.packageManager.getPackageInfo("moe.shizuku.privileged.api",0)}.isSuccess }
    val rows=listOf("Marka / model" to "${Build.MANUFACTURER} ${Build.MODEL}","Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})","Mimari" to Build.SUPPORTED_ABIS.joinToString(", "),"RAM" to formatSize(mem.totalMem),"Depolamalar" to "${roots.size}","Dosya erişimi" to if(permission)"İzin verildi" else "İzin yok","Shizuku" to if(shizuku)"Kurulu • Gelişmiş erişim bölümünden bağlanın" else "Kurulu değil • zorunlu değil","Root" to "Doğrulanmadı; yetki istenmedi","Android/data ve OBB" to "Standart erişimle kısıtlı","Direnç uyumluluğu" to "Belirsiz • doğrulanmış donanım verisi yok","Fiziksel müdahale" to "Yazılımla doğrulanamaz")
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item {Text("Otomatik tanılama",style=MaterialTheme.typography.titleLarge);Text("Bilgiler cihazdan okunur, dışarı gönderilmez.")}
        items(rows){(label,value)->Card{ListItem(headlineContent={Text(label)},supportingContent={Text(value)})}}
    }
}

@Composable
private fun SettingsPage(theme:String,onTheme:(String)->Unit,hidden:Boolean,onHidden:(Boolean)->Unit,thumbs:Boolean,onThumbs:(Boolean)->Unit,extensions:Boolean,onExtensions:(Boolean)->Unit,permission:Boolean,onPermission:()->Unit,autoUpdates:Boolean,onAutoUpdates:(Boolean)->Unit,checkingUpdate:Boolean,onCheckUpdate:()->Unit) {
    val context=LocalContext.current
    val p=remember {CleanupSettings.prefs(context)}
    var auto by remember{mutableStateOf(p.getBoolean("autoClean",false))}
    var retention by remember{mutableIntStateOf(p.getInt("retention",30))}
    var mask by remember{mutableIntStateOf(p.getInt("cleanupDays",127))}
    var hour by remember{mutableIntStateOf(p.getInt("cleanupHour",3))}
    var minute by remember{mutableIntStateOf(p.getInt("cleanupMinute",0))}
    var charge by remember{mutableStateOf(p.getBoolean("chargeOnly",false))}
    var confirmAuto by remember{mutableStateOf(false)}
    fun save(){p.edit().putBoolean("autoClean",auto).putInt("retention",retention).putInt("cleanupDays",mask).putInt("cleanupHour",hour).putInt("cleanupMinute",minute).putBoolean("chargeOnly",charge).apply();CleanupSettings.schedule(context)}
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Text("Görünüm",style=MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("Sistem","Açık","Koyu").forEach{t->FilterChip(selected=t==theme,onClick={onTheme(t)},label={Text(t)})}}
            SettingSwitch("Gizli dosya ve klasörleri göster",hidden,onHidden)
            SettingSwitch("Resim küçük önizlemeleri",thumbs,onThumbs)
            SettingSwitch("Dosya uzantılarını göster",extensions,onExtensions)
        }
        item { HorizontalDivider();Text("Güvenli erişim",style=MaterialTheme.typography.titleLarge);Text(if(permission)"Depolama izni aktif" else "Depolama izni verilmedi");OutlinedButton(onClick=onPermission){Text("Depolama iznini yönet")};Text("Shizuku ve root standart kullanım için gerekli değildir.") }
        item {
            HorizontalDivider();Text("Geri dönüşüm kutusu",style=MaterialTheme.typography.titleLarge)
            SettingSwitch("Otomatik temizleme",auto){ if(it)confirmAuto=true else {auto=false;save()} }
            Text("Saklama süresi")
            FlowRetention(retention){retention=it;save()}
            Text("Temizlenecek günler")
            listOf(listOf("Paz","Pzt","Sal","Çar"),listOf("Per","Cum","Cmt")).forEachIndexed{r,days->
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){days.forEachIndexed{i,d->val bit=1 shl (r*4+i);FilterChip(selected=(mask and bit)!=0,onClick={mask=mask xor bit;save()},label={Text(d)})}}
            }
            Text("Temizleme saati: %02d:%02d".format(hour,minute))
            Slider(value=hour.toFloat(),onValueChange={hour=it.toInt()},onValueChangeFinished={save()},valueRange=0f..23f,steps=22)
            Slider(value=minute.toFloat(),onValueChange={minute=it.toInt()},onValueChangeFinished={save()},valueRange=0f..59f,steps=58)
            SettingSwitch("Yalnız şarjdayken",charge){charge=it;save()}
            Text("Android arka plan kısıtlamaları nedeniyle işlem seçilen saatten sonra gerçekleşebilir. Süresiz saklama seçildiğinde otomatik silme yapılmaz.",style=MaterialTheme.typography.bodySmall)
        }
        item{
            HorizontalDivider()
            Text("Güncellemeler",style=MaterialTheme.typography.titleLarge)
            Text("TK Dosya Yöneticisi • Build ${UpdateCheck.installedBuild(context)}")
            Text("Bu cihaz: "+(if(UpdateCheck.variant(Build.SUPPORTED_ABIS)=="arm64")"ARM64 (64 bit ARM)" else "Universal"),style=MaterialTheme.typography.bodySmall)
            SettingSwitch("Açılışta otomatik kontrol",autoUpdates,onAutoUpdates)
            OutlinedButton(onClick=onCheckUpdate,enabled=!checkingUpdate){Text(if(checkingUpdate)"Kontrol ediliyor…" else "Güncellemeleri kontrol et")}
            Text("İnternet bağlantısı yalnız güncelleme kontrolü için gerekir; APK kurulumu Android onayıyla yapılır.",style=MaterialTheme.typography.bodySmall)
        }
    }
    if(confirmAuto)AlertDialog(onDismissRequest={confirmAuto=false},title={Text("Otomatik temizleme açılsın mı?")},text={Text("Saklama süresi dolmuş öğeler belirlediğiniz gün ve saatten sonra kalıcı olarak silinebilir.")},confirmButton={Button(onClick={auto=true;save();confirmAuto=false}){Text("Etkinleştir")}},dismissButton={TextButton(onClick={confirmAuto=false}){Text("Vazgeç")}})
}
@Composable
private fun SettingSwitch(label:String,checked:Boolean,onChange:(Boolean)->Unit){Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){Text(label,Modifier.weight(1f));Switch(checked=checked,onCheckedChange=onChange)}}
@Composable
private fun FlowRetention(retention:Int,onChange:(Int)->Unit){
    listOf(listOf(7,15,30),listOf(60,90,0)).forEach{days->Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){days.forEach{d->FilterChip(selected=retention==d,onClick={onChange(d)},label={Text(if(d==0)"Süresiz" else "$d gün")})}}}
}
